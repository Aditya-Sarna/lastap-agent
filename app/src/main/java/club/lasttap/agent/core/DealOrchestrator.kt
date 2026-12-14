package club.lasttap.agent.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Everything the screen, the voice and the floating bubble need to show. */
sealed interface DealState {
    data object Idle : DealState

    data class Comparing(val command: String, val category: Category, val apps: List<AppProgress>) : DealState

    data class Results(val command: String, val options: List<Option>, val apps: List<AppProgress>) : DealState {
        val cheapest: Option get() = options.first()
        /** How much the cheapest saves against the dearest option of the same kind, in rupees. */
        val savings: Int get() = (options.last().priceInr - options.first().priceInr).toInt()
    }

    data class Preparing(val command: String, val option: Option) : DealState

    data class Ready(val option: Option, val message: String) : DealState

    data class Error(val reason: ErrorReason, val detail: String = "") : DealState
}

enum class ErrorReason { SERVICE_OFF, NO_API_KEY, NOTHING_FOUND, NEEDS_USER, FAILED }

data class AppProgress(val app: TargetApp, val status: Status, val detail: String = "", val found: Int = 0) {
    enum class Status { WAITING, WORKING, DONE, FAILED, SKIPPED }
}

/**
 * The whole flow: work out what the user wants, check each app, sort by price,
 * then fill in the chosen one and stop before payment.
 */
class DealOrchestrator(
    private val scope: CoroutineScope,
    private val device: suspend () -> Device?,
    private val brain: suspend () -> Brain?,
    private val maxSteps: Int = 30,
) {
    private val _state = MutableStateFlow<DealState>(DealState.Idle)
    val state: StateFlow<DealState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private var job: Job? = null

    val isBusy: Boolean get() = state.value is DealState.Comparing || state.value is DealState.Preparing

    fun compare(command: String) {
        val text = command.trim()
        if (text.isEmpty()) return
        start {
            val (dev, br) = ready() ?: return@start
            val category = RequestParser.categoryOf(text)
            var apps = Apps.forCategory(category).map {
                if (dev.isInstalled(it)) AppProgress(it, AppProgress.Status.WAITING)
                else AppProgress(it, AppProgress.Status.SKIPPED, "Not installed")
            }
            fun update(i: Int, p: AppProgress) {
                apps = apps.toMutableList().also { it[i] = p }
                _state.value = DealState.Comparing(text, category, apps)
            }
            _state.value = DealState.Comparing(text, category, apps)

            val found = mutableListOf<Option>()
            var needsUser: String? = null
            val loop = AgentLoop(dev, br, maxSteps, ::log)
            apps.forEachIndexed { i, p ->
                if (p.status == AppProgress.Status.SKIPPED) return@forEachIndexed
                update(i, p.copy(status = AppProgress.Status.WORKING))
                val outcome = try {
                    loop.run(p.app, Prompts.compareGoal(category, text))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AgentLoop.Outcome(AgentLoop.Status.FAILED, e.message ?: e.javaClass.simpleName)
                }
                log("${p.app.name}: ${outcome.status.name.lowercase()} · ${outcome.message}")
                found += outcome.options
                if (outcome.status == AgentLoop.Status.NEEDS_USER) needsUser = outcome.message
                val ok = outcome.options.isNotEmpty()
                update(
                    i,
                    p.copy(
                        status = if (ok) AppProgress.Status.DONE else AppProgress.Status.FAILED,
                        detail = if (ok) "" else outcome.message,
                        found = outcome.options.size,
                    ),
                )
            }
            dev.returnToLastTap()

            _state.value = when {
                found.isNotEmpty() -> DealState.Results(text, found.sortedBy { it.priceInr }, apps)
                needsUser != null -> DealState.Error(ErrorReason.NEEDS_USER, needsUser!!)
                apps.all { it.status == AppProgress.Status.SKIPPED } ->
                    DealState.Error(ErrorReason.NOTHING_FOUND, "None of ${apps.joinToString { it.app.name }} is installed.")
                else -> DealState.Error(ErrorReason.NOTHING_FOUND)
            }
        }
    }

    fun prepare(command: String, option: Option) {
        val app = Apps.byName(option.app) ?: return
        start {
            val (dev, br) = ready() ?: return@start
            _state.value = DealState.Preparing(command, option)
            val outcome = try {
                AgentLoop(dev, br, maxSteps, ::log).run(app, Prompts.prefillGoal(command, option))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AgentLoop.Outcome(AgentLoop.Status.FAILED, e.message ?: e.javaClass.simpleName)
            }
            log("${app.name}: ${outcome.status.name.lowercase()} · ${outcome.message}")
            _state.value = when (outcome.status) {
                AgentLoop.Status.READY_FOR_PAYMENT, AgentLoop.Status.DONE -> DealState.Ready(option, outcome.message)
                AgentLoop.Status.NEEDS_USER -> DealState.Error(ErrorReason.NEEDS_USER, outcome.message)
                else -> DealState.Error(ErrorReason.FAILED, outcome.message)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = DealState.Idle
    }

    fun reset() = cancel()

    private fun start(block: suspend CoroutineScope.() -> Unit) {
        job?.cancel()
        _log.value = emptyList()
        job = scope.launch(block = block)
    }

    private suspend fun ready(): Pair<Device, Brain>? {
        val dev = device() ?: return null.also { _state.value = DealState.Error(ErrorReason.SERVICE_OFF) }
        val br = brain() ?: return null.also { _state.value = DealState.Error(ErrorReason.NO_API_KEY) }
        return dev to br
    }

    private fun log(line: String) {
        _log.value = (_log.value + line).takeLast(300)
    }
}

/** Understands what kind of request this is, in English or Hindi. */
object RequestParser {
    private val cab = Regex(
        """(?i)\b(cab|taxi|ride|auto|rickshaw|bike|uber|ola|rapido|airport|station|drop|pickup|gaadi|gadi)\b""" +
            """|कैब|टैक्सी|ऑटो|गाड़ी|गाडी|स्टेशन|एयरपोर्ट""",
    )
    private val dish = Regex(
        """(?i)\b(food|pizza|biryani|burger|dosa|idli|thali|paneer|chicken|momos?|noodles|lunch|dinner|breakfast|""" +
            """snack|swiggy|zomato|khana|khaana|hungry)\b|खाना|बिरयानी|पिज़्ज़ा|पिज्जा|नाश्ता""",
    )
    private val orderWords = Regex("""(?i)\b(order|eat|deliver|mangao|mangwa\w*)\b|ऑर्डर|मंगा|मँगा""")

    fun categoryOf(command: String): Category = when {
        dish.containsMatchIn(command) -> Category.FOOD
        cab.containsMatchIn(command) -> Category.CAB
        orderWords.containsMatchIn(command) -> Category.FOOD
        else -> Category.CAB
    }
}
