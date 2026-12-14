package club.lasttap.agent.core

/**
 * Masks personal data before any screen text leaves the phone.
 *
 * The agent only needs labels and prices. Phone numbers, emails, OTPs and long
 * account or card numbers are replaced with placeholders.
 */
object Redactor {
    private val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val indianPhone = Regex("""(?<![\d₹])(\+?91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}(?!\d)""")
    private val longNumber = Regex("""(?<![\d₹])(?:\d[ -]?){11,19}\d(?!\d)""")
    private val otp = Regex("""(?i)\b(otp|code|pin)\b([^\d]{0,20})\d{4,8}""")

    fun redact(text: String): String = text
        .replace(email, "[email]")
        .replace(otp) { "${it.groupValues[1]}${it.groupValues[2]}[code]" }
        .replace(indianPhone, "[phone]")
        .replace(longNumber, "[number]")
}
