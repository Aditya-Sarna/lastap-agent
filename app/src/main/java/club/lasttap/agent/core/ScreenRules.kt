package club.lasttap.agent.core

/** Screens the agent must hand back to the user instead of trying to get past. */
enum class Blocker { LOGIN, OTP, CAPTCHA }

/**
 * Reads a screen without asking the model: spots login, OTP and captcha screens
 * (which the agent must never fill in) and formats the screen for the model.
 */
object ScreenRules {
    private val otp = Regex("""(?i)\b(enter|verify)\b.{0,20}\b(otp|code)\b|\botp\b.{0,20}\bsent\b|one[- ]time password""")
    private val captcha = Regex("""(?i)captcha|i'?m not a robot|verify you are human""")
    private val login = Regex("""(?i)\b(log ?in|sign ?in|sign up|enter (your )?(mobile|phone) number|continue with (google|phone|email))\b""")

    fun blocker(screen: Screen): Blocker? {
        val groups = screen.elements.groupBy { it.windowId }.values
        return groups.firstNotNullOfOrNull { blocker(it) }
    }

    private fun blocker(elements: List<Element>): Blocker? {
        val text = elements.joinToString(" ") { it.label }
        return when {
            captcha.containsMatchIn(text) -> Blocker.CAPTCHA
            otp.containsMatchIn(text) -> Blocker.OTP
            // A login *link* on a normal screen is fine; a login screen has a text field and few elements.
            login.containsMatchIn(text) && elements.any { it.canType } && elements.size < 40 -> Blocker.LOGIN
            else -> null
        }
    }

    /** `[7] button "Auto ₹142" (tap)` per element, with personal data masked. */
    fun format(screen: Screen): String {
        if (screen.systemDialog) return "A system dialog is open."
        if (screen.elements.isEmpty()) return "(nothing readable on screen yet)"
        var window: Int? = null
        val lines = screen.elements.joinToString("\n") { e ->
            val heading = if (window != e.windowId) "Window ${e.windowId}:\n" else ""
            window = e.windowId
            val acts = buildList {
                if (e.canTap) add("tap")
                if (e.canType) add("type")
                if (e.canScroll) add("scroll")
            }
            val suffix = if (acts.isEmpty()) "" else " (${acts.joinToString()})"
            "$heading[${e.id}] ${e.kind} \"${Redactor.redact(e.label)}\"$suffix"
        }
        return "app: ${screen.packageName ?: "unknown"}\n$lines"
    }
}
