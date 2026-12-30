package club.lasttap.agent.device

/** Rapido draws its own pickup and drop boxes. Only their descriptions say what they are and what they hold. */
internal object DrawnField {
    private val drop = Regex("""(?i)\bdrop location input field\b""")
    private val pickup = Regex("""(?i)\bpickup location (is|input field)\b""")
    private val filledPickup = Regex("""(?i)\bpickup location is\s+[^\s.]""")

    fun isDrop(label: String) = drop.containsMatchIn(label)

    fun isPickup(label: String) = pickup.containsMatchIn(label)

    /**
     * True only if a cursor in a box that holds [text] must be in the box labelled [label], and not in one of the
     * [pickups]. An empty box counts only while every pickup box shows an address. If it is unclear, the answer is no.
     */
    fun hasCursor(text: String, label: String, pickups: List<String>): Boolean {
        val typed = text.trim()
        if (!isDrop(label)) return false
        if (typed.isEmpty()) return pickups.isNotEmpty() && pickups.all { filledPickup.containsMatchIn(it) }
        return label.contains(typed) && pickups.none { it.contains(typed, ignoreCase = true) }
    }
}
