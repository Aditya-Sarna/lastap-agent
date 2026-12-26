package club.lasttap.agent.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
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
                is Action.TypeText -> type(expected.current(action.id)?.node ?: return@withContext stale(), action.text)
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
                    canType = front && node.isEditable,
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
        val all = windows
        if (frontRoot(node.windowId, all) == null) return stale()
        for (window in all) {
            if (window.id == node.windowId) break
            if (Rect().also { window.getBoundsInScreen(it) }.contains(x, y)) return stale()
        }
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return if (dispatchGesture(gesture, null, null)) ActionResult.Ok("Sent tap [${saved.element.id}].")
        else ActionResult.Failed("Could not tap that element.")
    }

    // Reject overlapping siblings instead of guessing which view would receive the touch.
    private fun leafAt(root: AccessibilityNodeInfo, x: Int, y: Int): AccessibilityNodeInfo? {
        var node = root
        val bounds = Rect()
        while (node.packageName?.toString() == targetPackage && node.windowId == root.windowId) {
            if (SafetyGuard.isForbidden(label(node))) return null
            if (node.childCount == 0) return node
            var hit: AccessibilityNodeInfo? = null
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: return null
                child.getBoundsInScreen(bounds)
                if (!child.isVisibleToUser || !bounds.contains(x, y)) continue
                if (hit != null) return null
                hit = child
            }
            node = hit ?: return null
        }
        return null
    }

    private fun type(node: AccessibilityNodeInfo, value: String): ActionResult {
        if (!node.isEditable) return stale()
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (frontRoot(node.windowId) == null) return stale()
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) ActionResult.Ok("Typed.")
        else ActionResult.Failed("Could not type into the field.")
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
