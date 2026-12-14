package club.lasttap.agent.core

/**
 * The one hard rule of LastTap: the agent never presses a button that spends money
 * or commits the user to something.
 *
 * This runs in code on every tap, whatever the model asks for, so a confused or
 * manipulated model still cannot book a ride or place an order.
 *
 * When in doubt, block. A blocked tap costs the user one extra tap; a wrong booking costs money.
 */
object SafetyGuard {
    private val english = listOf(
        """\bbook\b""", """\bconfirm""", """\brequest\b""", """\bpay\b""", """\bpay now\b""",
        """proceed to pay""", """\bpayment\b""", """place order""", """\bplace\b.*\border\b""",
        """\bcheckout\b""", """\bcheck out\b""", """slide to""", """swipe to""", """\border now\b""",
        """\bbuy\b""", """\bsubscribe\b""", """\bpurchase\b""", """\bapply\b.*\bwallet\b""",
        """\bdelete\b""", """\bcancel ride\b""", """\bcancel order\b""",
    )

    // Common Hindi labels in Indian apps.
    private val hindi = listOf("बुक", "भुगतान", "पे करें", "ऑर्डर करें", "कन्फर्म", "पुष्टि")

    private val forbidden = Regex(english.joinToString("|"), RegexOption.IGNORE_CASE)

    /** True if any of the labels looks like a money-spending or committing button. */
    fun isForbidden(vararg labels: String?): Boolean =
        labels.filterNotNull().any { label -> forbidden.containsMatchIn(label) || hindi.any { label.contains(it) } }

    fun blocks(element: Element): Boolean = isForbidden(element.label, element.tapTargetText)
}
