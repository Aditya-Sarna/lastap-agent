package club.lasttap.agent.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Drives ONE app towards one goal:
 * read screen → model picks an action → safety check → act → read screen again.
 *
 * Pure Kotlin: the phone ([Device]) and the model ([Brain]) are passed in, so the whole
 * loop is unit-tested with fakes.
 */
class AgentLoop(
    private val device: Device,
    private val brain: Brain,
    private val maxSteps: Int = 30,
    private val log: (String) -> Unit = {},
) {
    enum class Status { DONE, READY_FOR_PAYMENT, FAILED, NEEDS_USER, NOT_INSTALLED }

    data class Outcome(
        val status: Status,
        val message: String,
        val options: List<Option> = emptyList(),
        val steps: Int = 0,
        val blocker: Blocker? = null,
    )

    suspend fun run(app: TargetApp, goal: String): Outcome {
        if (!device.isInstalled(app) || !device.launch(app)) {
            return Outcome(Status.NOT_INSTALLED, "${app.name} is not installed.")
        }
        var screen = device.readScreen()
        ScreenRules.blocker(screen)?.let { return needsUser(app, it, 0) }

        val session = brain.start(Prompts.SYSTEM, Prompts.TOOLS, Prompts.firstMessage(app, goal, ScreenRules.format(screen)))
        val options = mutableListOf<Option>()
        var results = emptyList<ToolResult>()
        var blockedTaps = 0

        for (step in 1..maxSteps) {
            currentCoroutineContext().ensureActive()
            val calls = try {
                session.next(results)
            } catch (e: BrainRefusedException) {
                return Outcome(Status.FAILED, "The model declined to continue.", options, step)
            }
            if (calls.isEmpty()) return Outcome(Status.FAILED, "The agent stopped without finishing.", options, step)

            val out = mutableListOf<ToolResult>()
            for (call in calls) {
                log("${app.name} · $step · ${describe(call, screen)}")
                when (call.name) {
                    "finish" -> {
                        val status = when (call.string("status")) {
                            "ready_for_payment" -> Status.READY_FOR_PAYMENT
                            "done" -> Status.DONE
                            else -> Status.FAILED
                        }
                        return Outcome(status, call.string("message").orEmpty(), options, step)
                    }
                    "report_options" -> {
                        val found = parseOptions(app.name, call.input["options"])
                        options += found
                        out += ToolResult(call.id, "Recorded ${found.size} options. Call finish unless the task asks for more.")
                    }
                    "wait" -> {
                        delay((call.int("seconds") ?: 2).coerceIn(1, 5) * 1000L)
                        out += ToolResult(call.id, "Waited.")
                    }
                    else -> {
                        val result = act(call, screen)
                        if (result.text.startsWith(BLOCKED)) blockedTaps++
                        out += result
                    }
                }
            }

            if (blockedTaps >= 3) {
                return Outcome(Status.FAILED, "Stopped: the agent kept trying to press a payment button.", options, step)
            }

            val before = screen.signature
            screen = device.readScreen()
            ScreenRules.blocker(screen)?.let { return needsUser(app, it, step, options) }

            val changed = if (screen.signature == before) "\n(The screen did not change.)" else ""
            val last = out.removeAt(out.lastIndex)
            out += last.copy(text = "${last.text}$changed\n\nCurrent screen:\n${ScreenRules.format(screen)}")
            results = out
        }
        return Outcome(Status.FAILED, "Took more than $maxSteps steps in ${app.name}.", options, maxSteps)
    }

    private suspend fun act(call: ToolCall, screen: Screen): ToolResult {
        val action: Action = when (call.name) {
            "tap" -> {
                val id = call.int("id") ?: return error(call, "tap needs an id.")
                val element = screen.byId(id) ?: return error(call, "No element [$id] on the current screen.")
                if (element.windowId != screen.elements.first().windowId) return error(call, "[$id] is behind another window.")
                if (SafetyGuard.blocks(element)) {
                    return ToolResult(
                        call.id,
                        "$BLOCKED [$id] looks like a book, confirm or pay button. LastTap never presses it; " +
                            "the user does. If everything else is ready, call finish with status ready_for_payment.",
                        isError = true,
                    )
                }
                Action.Tap(id)
            }
            "type_text" -> {
                val id = call.int("id") ?: return error(call, "type_text needs an id.")
                val element = screen.byId(id) ?: return error(call, "No element [$id] on the current screen.")
                if (!element.canType) return error(call, "[$id] is not a text field. Tap the search box first.")
                Action.TypeText(id, call.string("text").orEmpty())
            }
            "scroll" -> Action.Scroll(down = call.string("direction") != "up")
            "press_back" -> Action.Back
            else -> return error(call, "Unknown tool ${call.name}.")
        }
        return when (val r = device.perform(action)) {
            is ActionResult.Ok -> ToolResult(call.id, r.message)
            is ActionResult.Failed -> ToolResult(call.id, r.message, isError = true)
        }
    }

    private fun error(call: ToolCall, message: String) = ToolResult(call.id, message, isError = true)

    private fun needsUser(app: TargetApp, blocker: Blocker, step: Int, options: List<Option> = emptyList()) = Outcome(
        Status.NEEDS_USER,
        when (blocker) {
            Blocker.LOGIN -> "${app.name} wants you to log in. Open it once and sign in yourself."
            Blocker.OTP -> "${app.name} is asking for an OTP. LastTap never fills those in."
            Blocker.CAPTCHA -> "${app.name} is showing a captcha. Please solve it yourself."
        },
        options, step, blocker,
    )

    private fun describe(call: ToolCall, screen: Screen): String = when (call.name) {
        "tap" -> "tap \"${Redactor.redact(call.int("id")?.let { screen.byId(it)?.label }.orEmpty()).take(40)}\""
        "type_text" -> "type \"${Redactor.redact(call.string("text").orEmpty())}\""
        "scroll" -> "scroll ${call.string("direction")}"
        "press_back" -> "back"
        "wait" -> "wait ${call.int("seconds")}s"
        "report_options" -> "found prices"
        "finish" -> "finish: ${call.string("message")}"
        else -> call.name
    }

    companion object {
        const val BLOCKED = "BLOCKED:"

        @Suppress("UNCHECKED_CAST")
        fun parseOptions(app: String, raw: Any?): List<Option> =
            (raw as? List<*>).orEmpty().mapNotNull { item ->
                val o = item as? Map<String, Any?> ?: return@mapNotNull null
                val price = (o["price_inr"] as? Number)?.toDouble()
                    ?: o["price_inr"]?.toString()?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull()
                    ?: return@mapNotNull null
                if (price <= 0) return@mapNotNull null
                Option(
                    app = app,
                    name = o["name"]?.toString()?.trim().orEmpty().ifEmpty { "Option" },
                    priceInr = price,
                    etaMinutes = (o["eta_minutes"] as? Number)?.toInt(),
                    note = (o["note"] as? String)?.takeIf { it.isNotBlank() },
                )
            }
    }
}
