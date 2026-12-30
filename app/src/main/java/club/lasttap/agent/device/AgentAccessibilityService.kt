package club.lasttap.agent.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.InputMethod
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import club.lasttap.agent.LastTapApp
import club.lasttap.agent.core.Action
import club.lasttap.agent.core.ActionResult
import club.lasttap.agent.core.Device
import club.lasttap.agent.core.Element
import club.lasttap.agent.core.SafetyGuard
import club.lasttap.agent.core.Screen
import club.lasttap.agent.core.TargetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The agent's eyes and hands. Reads the screen of the supported apps and performs taps,
 * typing and scrolling. It decides nothing itself, and re-checks [SafetyGuard] on every tap.
 */
class AgentAccessibilityService : AccessibilityService() {

    companion object {
        private val _running = MutableStateFlow(false)
        /** True while the user has the service switched on. */
        val running: StateFlow<Boolean> = _running

        @Volatile private var instance: AgentAccessibilityService? = null

        /** The phone as a [Device], or null if the service is off. */
        fun device(): Device? = instance?.device

        private const val MAX_ELEMENTS = 160
        private const val MAX_LABEL = 90
        private const val QUIET_MS = 450L
        private const val MAX_WAIT_MS = 4_000L
        private const val MAX_TYPED = 1_000
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: ProgressOverlay? = null

    @Volatile private var lastEventAt = 0L
    private data class Target(val element: Element, val node: AccessibilityNodeInfo, val clickable: AccessibilityNodeInfo?) {
        val bounds = Rect().also { node.getBoundsInScreen(it) }
    }
    private data class FrontWindow(val id: Int, val targets: List<Target>)

    private var targetPackage: String? = null
    private var frontWindow: FrontWindow? = null

    override fun onServiceConnected() {
        instance = this
        _running.value = true
        val app = application as LastTapApp
        overlay = ProgressOverlay(this, onStop = { app.orchestrator.cancel() })
        scope.launch { app.orchestrator.state.collect { overlay?.show(it) } }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        instance = null
        frontWindow = null
        targetPackage = null
        _running.value = false
        overlay?.hide()
        scope.cancel()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        lastEventAt = SystemClock.uptimeMillis()
    }

    override fun onInterrupt() {}

    private val device = object : Device {
        override fun isInstalled(app: TargetApp) =
            packageManager.getLaunchIntentForPackage(app.packageName) != null

        override suspend fun launch(app: TargetApp): Boolean = withContext(Dispatchers.Main) {
            targetPackage = null
            frontWindow = null
            val intent = packageManager.getLaunchIntentForPackage(app.packageName) ?: return@withContext false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(intent)
            targetPackage = app.packageName
            delay(1_200)
            true
        }

        override suspend fun readScreen(): Screen {
            waitForQuiet()
            return withContext(Dispatchers.Default) { capture() }
        }

        override suspend fun perform(action: Action): ActionResult = withContext(Dispatchers.Default) {
            // A second action needs a fresh capture, even if the model sent both at once.
            val expected = frontWindow ?: return@withContext stale()
            frontWindow = null
            val root = frontRoot(expected.id) ?: return@withContext stale()

            when (action) {
                is Action.Tap -> tap(expected.current(action.id) ?: return@withContext stale())
                is Action.TypeText -> type(expected.current(action.id) ?: return@withContext stale(), action.text)
                is Action.Scroll -> scroll(root, action.down)
                Action.Back ->
                    if (performGlobalAction(GLOBAL_ACTION_BACK)) ActionResult.Ok("Pressed back.")
                    else ActionResult.Failed("Back did nothing.")
            }
        }

        override suspend fun returnToLastTap() = withContext(Dispatchers.Main) {
            packageManager.getLaunchIntentForPackage(packageName)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                startActivity(it)
            }
            Unit
        }
    }

    /** Waits until the app stops redrawing (no events for [QUIET_MS]), at most [MAX_WAIT_MS]. */
    private suspend fun waitForQuiet() {
        val start = SystemClock.uptimeMillis()
        delay(250)
        while (SystemClock.uptimeMillis() - start < MAX_WAIT_MS) {
            if (SystemClock.uptimeMillis() - lastEventAt >= QUIET_MS) return
            delay(100)
        }
    }

    // Android returns the top window first. Ignore the IME, our overlay and passive system bars.
    private fun interactiveWindows(all: List<AccessibilityWindowInfo>) = all.filter {
        it.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
            (it.type == AccessibilityWindowInfo.TYPE_SYSTEM && (it.isFocused || it.isActive))
    }

    // Some system pickers take focus without exposing their own accessibility window.
    private fun List<AccessibilityWindowInfo>.hasSystemDialog() =
        firstOrNull()?.type == AccessibilityWindowInfo.TYPE_SYSTEM || none { it.isFocused || it.isActive }

    private fun frontRoot(id: Int, all: List<AccessibilityWindowInfo> = windows): AccessibilityNodeInfo? {
        val ordered = interactiveWindows(all)
        val top = ordered.firstOrNull() ?: return null
        if (top.id != id || ordered.hasSystemDialog()) return null
        return top.root?.takeIf { it.packageName?.toString() == targetPackage }
    }

    private fun capture(): Screen {
        frontWindow = null
        val pkg = targetPackage ?: return Screen.EMPTY
        val ordered = interactiveWindows(windows)
        val top = ordered.firstOrNull() ?: return Screen.EMPTY
        if (ordered.hasSystemDialog()) return Screen.EMPTY.copy(systemDialog = true)
        val first = top.root ?: return Screen.EMPTY
        val owner = first.packageName?.toString()
        if (owner != pkg) {
            // Android permission prompts can also be application windows.
            val system = owner == "android" || owner?.endsWith(".permissioncontroller") == true ||
                owner?.endsWith(".packageinstaller") == true
            return Screen.EMPTY.copy(systemDialog = system)
        }
        val targets = mutableListOf<Target>()
        val elements = mutableListOf<Element>()

        fun walk(node: AccessibilityNodeInfo) {
            if (elements.size >= MAX_ELEMENTS || !node.isVisibleToUser || node.packageName?.toString() != pkg) return
            val label = label(node)
            val canTap = node.isClickable || node.isLongClickable
            if (label.isNotBlank() || canTap || node.isEditable || node.isScrollable) {
                val front = node.windowId == top.id
                val clickable = if (front) clickTarget(node) else null
                val element = Element(
                    id = elements.size,
                    kind = node.className?.toString()?.substringAfterLast('.')?.lowercase() ?: "view",
                    label = label,
                    canTap = clickable != null,
                    canType = front && (node.isEditable || isDrawnField(label)),
                    canScroll = front && node.isScrollable,
                    tapTargetText = clickable?.let { fullText(it) } ?: label,
                    windowId = node.windowId,
                )
                elements += element
                if (front) targets += Target(element, node, clickable)
            }
            for (i in 0 until node.childCount) {
                if (elements.size >= MAX_ELEMENTS) break
                node.getChild(i)?.let(::walk)
            }
        }
        walk(first)
        for (window in ordered.drop(1)) {
            if (elements.size >= MAX_ELEMENTS) break
            if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION) window.root?.let(::walk)
        }
        frontWindow = FrontWindow(top.id, targets)
        return Screen(pkg, elements)
    }

    private fun label(node: AccessibilityNodeInfo): String =
        listOfNotNull(node.text, node.contentDescription, node.hintText)
            .map { it.toString().trim() }.filter { it.isNotEmpty() }.distinct()
            .joinToString(" | ").replace('\n', ' ').take(MAX_LABEL)

    private fun fullText(node: AccessibilityNodeInfo, depth: Int = 0): String {
        if (depth > 5 || node.packageName?.toString() != targetPackage) return ""
        val kids = (0 until node.childCount).mapNotNull { node.getChild(it) }.joinToString(" ") { fullText(it, depth + 1) }
        return "${label(node)} $kids".trim()
    }

    private fun clickTarget(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = node
        var hops = 0
        while (n != null && hops < 8 && n.windowId == node.windowId && n.packageName?.toString() == targetPackage) {
            if (n.isClickable) return n
            n = n.parent
            hops++
        }
        return null
    }

    private fun stale() = ActionResult.Failed("The window or element changed. Read the new screen.")

    private fun Target.refresh() = node.refresh() && node.isVisibleToUser && node.isEnabled &&
        node.windowId == element.windowId && node.packageName?.toString() == targetPackage && label(node) == element.label

    private fun FrontWindow.current(index: Int): Target? = targets.getOrNull(index)?.takeIf {
        it.element.id == index && it.refresh()
    }

    private fun checkTap(saved: Target): ActionResult.Failed? {
        val (element, node, target) = saved
        if (clickTarget(node) != target) return stale()
        if (target != null && (!target.refresh() || !target.isVisibleToUser || !target.isClickable || !target.isEnabled ||
                target.windowId != element.windowId || target.packageName?.toString() != targetPackage)
        ) return stale()
        val text = target?.let { fullText(it) } ?: label(node)
        if (SafetyGuard.isForbidden(label(node), text)) {
            return ActionResult.Failed("BLOCKED: that looks like a payment button.")
        }
        return if (text == element.tapTargetText) null else stale()
    }

    private suspend fun tap(saved: Target): ActionResult {
        checkTap(saved)?.let { return it }
        if (frontRoot(saved.node.windowId) == null) return stale()
        if (saved.clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            return ActionResult.Ok("Tapped [${saved.element.id}].")
        }

        // A failed click can still open a dialog. Recheck after the screen settles.
        waitForQuiet()
        return tapCentre(saved)
    }

    private fun tapCentre(saved: Target): ActionResult {
        val r = saved.bounds
        val node = saved.node
        if (r.isEmpty || saved.element.label.isBlank()) return stale()
        val x = r.centerX()
        val y = r.centerY()
        val root = frontRoot(node.windowId) ?: return stale()
        if (leafAt(root, x, y) != node) return stale()
        if (!saved.refresh() || r != Rect().also { node.getBoundsInScreen(it) }) return stale()
        checkTap(saved)?.let { return it }
        if (isCovered(node.windowId, x, y)) return stale()
        return if (dispatchTap(r)) ActionResult.Ok("Sent tap [${saved.element.id}].")
        else ActionResult.Failed("Could not tap that element.")
    }

    /** True if another window, such as the keyboard, is in front of this point. */
    private fun isCovered(windowId: Int, x: Int, y: Int): Boolean {
        val all = windows
        if (frontRoot(windowId, all) == null) return true
        return all.takeWhile { it.id != windowId }.any { w -> Rect().also { w.getBoundsInScreen(it) }.contains(x, y) }
    }

    private fun dispatchTap(r: Rect): Boolean {
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    // Reject overlapping siblings instead of guessing which view would receive the touch. Only empty layers are ignored:
    // Rapido keeps several over its whole home screen.
    private fun leafAt(root: AccessibilityNodeInfo, x: Int, y: Int): AccessibilityNodeInfo? {
        var node = root
        val bounds = Rect()
        while (node.packageName?.toString() == targetPackage && node.windowId == root.windowId) {
            if (SafetyGuard.isForbidden(label(node))) return null
            if (node.childCount == 0) return node
            val hits = mutableListOf<AccessibilityNodeInfo>()
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: return null
                child.getBoundsInScreen(bounds)
                if (child.isVisibleToUser && bounds.contains(x, y)) hits += child
            }
            node = hits.singleOrNull() ?: hits.singleOrNull { !isEmptyLayer(it) } ?: return null
        }
        return null
    }

    /** True if neither this view nor anything inside it has text or reacts to the user. */
    private fun isEmptyLayer(node: AccessibilityNodeInfo): Boolean =
        label(node).isEmpty() && !node.isClickable && !node.isLongClickable && !node.isFocusable && !node.isEditable &&
            !node.isScrollable && (0 until node.childCount).all { i -> node.getChild(i)?.let(::isEmptyLayer) == true }

    private suspend fun type(saved: Target, value: String): ActionResult {
        val node = saved.node
        if (!node.isEditable) {
            // The cursor may still be in the pickup box: move it here first, or the pickup would be overwritten.
            if (!isDrawnField(saved.element.label) || !tapDrawnField(saved)) return stale()
            waitForQuiet()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !saved.refresh()) return stale()
            val root = frontRoot(node.windowId) ?: return stale()
            // Keep the connection that was checked: it goes dead, instead of moving along, if another field takes over.
            val connection = keyboardIn(label(node), pickupLabels(root)) ?: return stale()
            return if (typeWithKeyboard(connection, value)) ActionResult.Ok("Typed with the keyboard.")
            else ActionResult.Failed("Could not confirm the typed text. The field may be empty now. Read the new screen.")
        }
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (frontRoot(node.windowId) == null) return stale()
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) ActionResult.Ok("Typed.")
        else ActionResult.Failed("Could not type into the field.")
    }

    /**
     * The keyboard's connection to the drawn field with this [label], or null if it may be typing somewhere else.
     * Such a field doesn't report focus, so [DrawnField.hasCursor] compares texts.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun keyboardIn(label: String, pickups: List<String>): InputMethod.AccessibilityInputConnection? {
        val keyboard = inputMethod?.takeIf { it.currentInputStarted } ?: return null
        val connection = keyboard.currentInputConnection ?: return null
        if (keyboard.currentInputEditorInfo?.packageName != targetPackage) return null
        val text = textIn(connection) ?: return null
        return connection.takeIf { DrawnField.hasCursor(text, label, pickups) }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun textIn(connection: InputMethod.AccessibilityInputConnection): String? =
        connection.getSurroundingText(MAX_TYPED, MAX_TYPED, 0)?.text?.toString()

    /** The full descriptions of the pickup boxes on the screen. */
    private fun pickupLabels(node: AccessibilityNodeInfo): List<String> {
        if (!node.isVisibleToUser) return emptyList()
        val own = node.contentDescription?.toString()?.takeIf { DrawnField.isPickup(it) }
        return listOfNotNull(own) + (0 until node.childCount).flatMap { i -> node.getChild(i)?.let(::pickupLabels).orEmpty() }
    }

    private fun isDrawnField(label: String): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && DrawnField.isDrop(label) &&
            inputMethod?.currentInputStarted == true

    /** Puts the cursor in a drawn field, unless anything that reacts to taps, or a payment button, is at that point. */
    private fun tapDrawnField(saved: Target): Boolean {
        val r = saved.bounds
        val root = frontRoot(saved.node.windowId) ?: return false
        if (r.isEmpty || r != Rect().also { saved.node.getBoundsInScreen(it) }) return false
        if (hasButtonAt(root, r.centerX(), r.centerY()) || isCovered(saved.node.windowId, r.centerX(), r.centerY())) return false
        return dispatchTap(r)
    }

    private fun hasButtonAt(node: AccessibilityNodeInfo, x: Int, y: Int): Boolean {
        if (!node.isVisibleToUser) return false
        val here = Rect().also { node.getBoundsInScreen(it) }.contains(x, y)
        if (here && (node.isClickable || SafetyGuard.isForbidden(label(node)))) return true
        return (0 until node.childCount).any { i -> node.getChild(i)?.let { hasButtonAt(it, x, y) } == true }
    }

    /** Replaces the text of a drawn field the way a keyboard would. True once the field holds exactly [value]. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun typeWithKeyboard(connection: InputMethod.AccessibilityInputConnection, value: String): Boolean {
        // An empty commit ends a half-typed word, which the delete would otherwise leave behind.
        connection.commitText("", 1, null)
        connection.deleteSurroundingText(MAX_TYPED, MAX_TYPED)
        connection.commitText(value, 1, null)
        // These calls report nothing, so read the text back. The app may need a moment to show it.
        repeat(5) {
            if (textIn(connection)?.trim() == value.trim()) return true
            delay(100)
        }
        return false
    }

    private fun scroll(root: AccessibilityNodeInfo, down: Boolean): ActionResult {
        val target = findScrollable(root) ?: return ActionResult.Failed("Nothing on this screen scrolls.")
        val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return if (target.performAction(action)) ActionResult.Ok("Scrolled.") else ActionResult.Failed("Can't scroll further.")
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.packageName?.toString() != targetPackage) return null
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) node.getChild(i)?.let { c -> findScrollable(c)?.let { return it } }
        return null
    }
}
