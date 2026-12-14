package club.lasttap.agent.device

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import club.lasttap.agent.R
import club.lasttap.agent.core.AppProgress
import club.lasttap.agent.core.DealState

/**
 * A small pill shown over other apps while LastTap is working, with a Stop button.
 * The user always sees when the agent is in control, and can take it back with one tap.
 */
class ProgressOverlay(private val service: AccessibilityService, private val onStop: () -> Unit) {

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: LinearLayout? = null
    private var text: TextView? = null

    fun show(state: DealState) {
        val message = when (state) {
            is DealState.Comparing -> {
                val current = state.apps.firstOrNull { it.status == AppProgress.Status.WORKING }
                current?.let { service.getString(R.string.overlay_checking, it.app.name) }
                    ?: service.getString(R.string.overlay_working)
            }
            is DealState.Preparing -> service.getString(R.string.overlay_preparing, state.option.app)
            else -> null
        }
        if (message == null) hide() else ensureView().also { text?.text = message }
    }

    fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        text = null
    }

    private fun ensureView(): View {
        view?.let { return it }
        val d = service.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val label = TextView(service).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
        }
        val stop = TextView(service).apply {
            text = service.getString(R.string.stop)
            setTextColor(0xFFFFD54F.toInt())
            textSize = 14f
            setPadding(dp(16), 0, 0, 0)
            contentDescription = service.getString(R.string.overlay_stop_description)
            setOnClickListener { onStop() }
        }
        val pill = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(0xE6212121.toInt())
            }
            addView(label)
            addView(stop)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(32)
        }
        wm.addView(pill, params)
        view = pill
        text = label
        return pill
    }
}
