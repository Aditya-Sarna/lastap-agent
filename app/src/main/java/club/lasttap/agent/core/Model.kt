package club.lasttap.agent.core

/** What the user wants: a ride or a meal. Decides which apps are compared. */
enum class Category { CAB, FOOD }

/** An app LastTap can drive. Add a new one in [Apps] and in the manifest. */
data class TargetApp(val name: String, val packageName: String, val category: Category)

object Apps {
    val all = listOf(
        TargetApp("Uber", "com.ubercab", Category.CAB),
        TargetApp("Ola", "com.olacabs.customer", Category.CAB),
        TargetApp("Rapido", "com.rapido.passenger", Category.CAB),
        TargetApp("Swiggy", "in.swiggy.android", Category.FOOD),
        TargetApp("Zomato", "com.application.zomato", Category.FOOD),
    )

    fun forCategory(category: Category) = all.filter { it.category == category }
    fun byName(name: String) = all.firstOrNull { it.name.equals(name, ignoreCase = true) }
}

/** One priced choice found inside an app, e.g. "Rapido · Auto · ₹142". */
data class Option(
    val app: String,
    val name: String,
    val priceInr: Double,
    val etaMinutes: Int? = null,
    val note: String? = null,
)

/** One element of the current screen, as the agent sees it. */
data class Element(
    val id: Int,
    val kind: String,
    val label: String,
    val canTap: Boolean = false,
    val canType: Boolean = false,
    val canScroll: Boolean = false,
    /** All text of the clickable element a tap would actually hit. Used by [SafetyGuard]. */
    val tapTargetText: String = label,
    val windowId: Int? = null,
)

data class Screen(val packageName: String?, val elements: List<Element>, val systemDialog: Boolean = false) {
    fun byId(id: Int): Element? = elements.firstOrNull { it.id == id }

    /** Cheap fingerprint to notice that an action changed nothing. */
    val signature: Int get() = elements.joinToString("\u0001", prefix = systemDialog.toString()) {
        "${it.windowId}:${it.label}"
    }.hashCode()

    val allText: String get() = elements.joinToString(" ") { it.label }

    companion object {
        val EMPTY = Screen(null, emptyList())
    }
}

sealed interface Action {
    data class Tap(val id: Int) : Action
    data class TypeText(val id: Int, val text: String) : Action
    data class Scroll(val down: Boolean) : Action
    data object Back : Action
}

sealed interface ActionResult {
    data class Ok(val message: String) : ActionResult
    data class Failed(val message: String) : ActionResult
}

/** The phone, as the agent needs it. Implemented by the accessibility service; faked in tests. */
interface Device {
    fun isInstalled(app: TargetApp): Boolean
    suspend fun launch(app: TargetApp): Boolean
    /** Waits for the screen to stop changing, then reads it. */
    suspend fun readScreen(): Screen
    suspend fun perform(action: Action): ActionResult
    suspend fun returnToLastTap()
}
