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
        val text = screen.allText
        return when {
            captcha.containsMatchIn(text) -> Blocker.CAPTCHA
            otp.containsMatchIn(text) -> Blocker.OTP
            // A login *link* on a normal screen is fine; a login screen has a text field and few elements.
            login.containsMatchIn(text) && screen.elements.any { it.canType } && screen.elements.size < 40 -> Blocker.LOGIN
            else -> null
        }
    }

    /** `[7] button "Auto ₹142" (tap)` per element, with personal data masked. */
    fun format(screen: Screen): String {
        if (screen.elements.isEmpty()) return "(nothing readable on screen yet)"
        val lines = screen.elements.joinToString("\n") { e ->
            val acts = buildList {
                if (e.canTap) add("tap")
                if (e.canType) add("type")
                if (e.canScroll) add("scroll")
            }
            val suffix = if (acts.isEmpty()) "" else " (${acts.joinToString()})"
            "[${e.id}] ${e.kind} \"${Redactor.redact(e.label)}\"$suffix"
        }
        return "app: ${screen.packageName ?: "unknown"}\n$lines"
    }
}
