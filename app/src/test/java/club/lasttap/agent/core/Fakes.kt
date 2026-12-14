package club.lasttap.agent.core

/** A phone that shows a fixed sequence of screens and records every action. */
class FakeDevice(
    private val screens: MutableList<Screen>,
    private val installed: Set<String> = Apps.all.map { it.packageName }.toSet(),
) : Device {
    val actions = mutableListOf<Action>()
    val launched = mutableListOf<String>()
    var returnedHome = false
    private var current: Screen = screens.firstOrNull() ?: Screen.EMPTY

    override fun isInstalled(app: TargetApp) = app.packageName in installed
    override suspend fun launch(app: TargetApp): Boolean { launched += app.name; return true }

    override suspend fun readScreen(): Screen {
        if (screens.isNotEmpty()) current = screens.removeAt(0)
        return current
    }

    override suspend fun perform(action: Action): ActionResult {
        actions += action
        return ActionResult.Ok("ok")
    }

    override suspend fun returnToLastTap() { returnedHome = true }
}

/** A model that replies with a fixed script of tool calls and records what it was sent. */
class ScriptedBrain(private val turns: List<List<ToolCall>>) : Brain {
    val firstMessages = mutableListOf<String>()
    val received = mutableListOf<List<ToolResult>>()

    override fun start(system: String, tools: List<ToolSpec>, firstMessage: String): BrainSession {
        firstMessages += firstMessage
        var i = 0
        return object : BrainSession {
            override suspend fun next(results: List<ToolResult>): List<ToolCall> {
                received += results
                return turns.getOrElse(i++) { emptyList() }
            }
        }
    }
}

private var nextId = 0
fun call(name: String, vararg input: Pair<String, Any?>) = ToolCall("call_${nextId++}", name, mapOf(*input))

fun screen(vararg labels: String, pkg: String = "com.rapido.passenger", typeable: Set<Int> = emptySet()) =
    Screen(pkg, labels.mapIndexed { i, l -> Element(i, "button", l, canTap = true, canType = i in typeable) })

val RAPIDO = Apps.byName("Rapido")!!
