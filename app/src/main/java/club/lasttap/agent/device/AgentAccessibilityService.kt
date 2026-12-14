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
    private var nodes: Map<Int, AccessibilityNodeInfo> = emptyMap()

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
            val intent = packageManager.getLaunchIntentForPackage(app.packageName) ?: return@withContext false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            startActivity(intent)
            delay(1_200)
            true
        }

        override suspend fun readScreen(): Screen {
            waitForQuiet()
            return withContext(Dispatchers.Default) { capture() }
        }

        override suspend fun perform(action: Action): ActionResult = withContext(Dispatchers.Default) {
            when (action) {
                is Action.Tap -> tap(action.id)
                is Action.TypeText -> type(action.id, action.text)
                is Action.Scroll -> scroll(action.down)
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

    private fun capture(): Screen {
        val root = rootInActiveWindow ?: return Screen.EMPTY
        val map = LinkedHashMap<Int, AccessibilityNodeInfo>()
        val elements = mutableListOf<Element>()

        fun walk(node: AccessibilityNodeInfo) {
            if (elements.size >= MAX_ELEMENTS || !node.isVisibleToUser) return
            val label = label(node)
            val canTap = node.isClickable || node.isLongClickable
            if (label.isNotBlank() || canTap || node.isEditable || node.isScrollable) {
                val id = elements.size
                map[id] = node
                elements += Element(
                    id = id,
                    kind = node.className?.toString()?.substringAfterLast('.')?.lowercase() ?: "view",
                    label = label,
                    canTap = canTap || hasClickableAncestor(node),
                    canType = node.isEditable,
                    canScroll = node.isScrollable,
                    tapTargetText = clickTarget(node)?.let { fullText(it) } ?: label,
                )
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::walk)
        }
        walk(root)
        nodes = map
        return Screen(root.packageName?.toString(), elements)
    }

    private fun label(node: AccessibilityNodeInfo): String =
        listOfNotNull(node.text, node.contentDescription, node.hintText)
            .map { it.toString().trim() }.filter { it.isNotEmpty() }.distinct()
            .joinToString(" | ").replace('\n', ' ').take(MAX_LABEL)

    private fun fullText(node: AccessibilityNodeInfo, depth: Int = 0): String {
        if (depth > 5) return ""
        val kids = (0 until node.childCount).mapNotNull { node.getChild(it) }.joinToString(" ") { fullText(it, depth + 1) }
        return "${label(node)} $kids".trim()
    }

    private fun clickTarget(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = node
        var hops = 0
        while (n != null && hops < 8) {
            if (n.isClickable) return n
            n = n.parent
            hops++
        }
        return null
    }

    private fun hasClickableAncestor(node: AccessibilityNodeInfo) = clickTarget(node) != null

    private fun tap(id: Int): ActionResult {
        val node = nodes[id] ?: return ActionResult.Failed("Element [$id] is gone. Read the new screen.")
        val target = clickTarget(node)
        // Defence in depth: the agent loop already checked, but the phone checks again.
        if (SafetyGuard.isForbidden(label(node), target?.let { fullText(it) })) {
            return ActionResult.Failed("BLOCKED: that looks like a payment button.")
        }
        if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return ActionResult.Ok("Tapped [$id].")
        return tapCentre(node)
    }

    /** Some apps draw buttons that aren't marked clickable: tap the middle of the element instead. */
    private fun tapCentre(node: AccessibilityNodeInfo): ActionResult {
        val r = Rect().also { node.getBoundsInScreen(it) }
        if (r.isEmpty) return ActionResult.Failed("That element has no size on screen.")
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return if (dispatchGesture(gesture, null, null)) ActionResult.Ok("Tapped the element.")
        else ActionResult.Failed("Could not tap that element.")
    }

    private fun type(id: Int, value: String): ActionResult {
        val node = nodes[id] ?: return ActionResult.Failed("Element [$id] is gone.")
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) ActionResult.Ok("Typed.")
        else ActionResult.Failed("Could not type into [$id].")
    }

    private fun scroll(down: Boolean): ActionResult {
        val root = rootInActiveWindow ?: return ActionResult.Failed("Screen not readable.")
        val target = findScrollable(root) ?: return ActionResult.Failed("Nothing on this screen scrolls.")
        val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return if (target.performAction(action)) ActionResult.Ok("Scrolled.") else ActionResult.Failed("Can't scroll further.")
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) node.getChild(i)?.let { c -> findScrollable(c)?.let { return it } }
        return null
    }
}
