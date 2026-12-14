package club.lasttap.agent.core

/** A tool the model may call. [schema] is a JSON Schema object as plain maps and lists. */
data class ToolSpec(val name: String, val description: String, val schema: Map<String, Any?>)

data class ToolCall(val id: String, val name: String, val input: Map<String, Any?>) {
    fun int(key: String): Int? = (input[key] as? Number)?.toInt() ?: (input[key] as? String)?.toIntOrNull()
    fun string(key: String): String? = input[key]?.toString()
}

data class ToolResult(val callId: String, val text: String, val isError: Boolean = false)

/** The model that decides what to tap next. Implemented with Claude; scripted in tests. */
interface Brain {
    fun start(system: String, tools: List<ToolSpec>, firstMessage: String): BrainSession
}

interface BrainSession {
    /** Sends the results of the previous calls (empty on the first turn) and returns the next calls. */
    suspend fun next(results: List<ToolResult>): List<ToolCall>
}

/** The model declined to continue (safety classifier). */
class BrainRefusedException(message: String) : Exception(message)
