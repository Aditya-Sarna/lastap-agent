package club.lasttap.agent.llm

import club.lasttap.agent.core.Brain
import club.lasttap.agent.core.BrainRefusedException
import club.lasttap.agent.core.BrainSession
import club.lasttap.agent.core.ToolCall
import club.lasttap.agent.core.ToolResult
import club.lasttap.agent.core.ToolSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The Gemini models a user can pick in Settings. Each step is a small decision, so both think as little as is safe. */
enum class GeminiModel(val id: String, val thinkingLevel: String) {
    FASTEST("gemini-3.5-flash-lite", "minimal"),
    SMARTER("gemini-helium", "low"),
}

/** [Brain] backed by the Gemini generateContent API, using a manual tool-use loop. */
class GeminiBrain internal constructor(private val model: GeminiModel, private val post: suspend (String) -> Reply) : Brain {

    constructor(apiKey: String, model: GeminiModel) : this(model, { body -> httpPost(apiKey, model, body) })

    internal class Reply(val code: Int, val body: String)

    override fun start(system: String, tools: List<ToolSpec>, firstMessage: String): BrainSession {
        val contents = JSONArray().put(JSONObject().put("role", "user").put("parts", textParts(firstMessage)))
        val request = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", textParts(system)))
            .put("contents", contents)
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", JSONArray(tools.map { it.toDeclaration() }))))
            // The agent loop only understands tool calls, so never let the model answer with plain text.
            .put("toolConfig", JSONObject().put("functionCallingConfig", JSONObject().put("mode", "ANY")))
            .put(
                "generationConfig",
                JSONObject()
                    .put("maxOutputTokens", 16_000)
                    .put("thinkingConfig", JSONObject().put("thinkingLevel", model.thinkingLevel)),
            )

        return object : BrainSession {
            /** The calls of the last turn by our own id: Gemini's id is optional, and its name and id go back with each result. */
            private var pending = emptyMap<String, JSONObject>()

            override suspend fun next(results: List<ToolResult>): List<ToolCall> {
                if (results.isNotEmpty()) {
                    val parts = JSONArray(results.map { toResponsePart(it, pending.getValue(it.callId)) })
                    contents.put(JSONObject().put("role", "user").put("parts", parts))
                }
                val content = contentOf(generate(request.toString()))
                val parts = content.optJSONArray("parts") ?: return emptyList()
                // Sent back untouched: Gemini rejects the next step if a thought signature is missing.
                contents.put(content)

                pending = (0 until parts.length())
                    .mapNotNull { parts.getJSONObject(it).optJSONObject("functionCall") }
                    .withIndex()
                    .associate { (i, call) -> "call_$i" to call }
                return pending.map { (id, call) ->
                    ToolCall(id, call.getString("name"), call.optJSONObject("args")?.toMap().orEmpty())
                }
            }
        }
    }

    /** Sends one request, waiting and retrying when Gemini is busy or a per-minute limit is hit. */
    private suspend fun generate(body: String): JSONObject {
        var attempt = 0
        while (true) {
            val last = attempt == MAX_RETRIES
            val wait = try {
                val reply = post(body)
                if (reply.code in 200..299) return JSONObject(reply.body)
                val wait = retryDelay(reply, attempt)
                if (last || wait == null) throw GeminiException("Gemini error ${reply.code}: ${errorMessage(reply)}")
                wait
            } catch (e: IOException) {
                if (last) throw e
                backoff(attempt)
            }
            delay(wait)
            attempt++
        }
    }

    private class GeminiException(message: String) : Exception(message)

    private companion object {
        const val URL_MODELS = "https://generativelanguage.googleapis.com/v1beta/models"
        const val MAX_RETRIES = 3
        const val MAX_WAIT_MS = 60_000L

        /** Finish reasons that mean the model, or its safety filter, declined. */
        val REFUSALS = setOf("SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "ESCALATION")

        suspend fun httpPost(apiKey: String, model: GeminiModel, body: String): Reply = withContext(Dispatchers.IO) {
            val connection = URL("$URL_MODELS/${model.id}:generateContent").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("x-goog-api-key", apiKey)
                connection.outputStream.use { it.write(body.toByteArray()) }
                val code = connection.responseCode
                val stream = if (code < 400) connection.inputStream else connection.errorStream
                Reply(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
            } finally {
                connection.disconnect()
            }
        }

        fun textParts(text: String): JSONArray = JSONArray().put(JSONObject().put("text", text))

        fun ToolSpec.toDeclaration(): JSONObject {
            val declaration = JSONObject().put("name", name).put("description", description)
            // A tool without parameters must leave the schema out.
            if ((schema["properties"] as? Map<*, *>).isNullOrEmpty()) return declaration
            return declaration.put("parametersJsonSchema", JSONObject(schema))
        }

        fun toResponsePart(result: ToolResult, call: JSONObject): JSONObject {
            val response = JSONObject()
                .put("name", call.getString("name"))
                .put("response", JSONObject().put(if (result.isError) "error" else "result", result.text))
            if (call.has("id")) response.put("id", call.getString("id"))
            return JSONObject().put("functionResponse", response)
        }

        fun contentOf(response: JSONObject): JSONObject {
            val blocked = response.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            if (blocked.isNotEmpty()) throw BrainRefusedException("Gemini declined this step ($blocked).")
            val candidate = response.optJSONArray("candidates")?.optJSONObject(0)
                ?: throw GeminiException("Gemini sent an empty answer.")
            val reason = candidate.optString("finishReason")
            if (reason in REFUSALS) throw BrainRefusedException("Gemini declined this step ($reason).")
            if (reason.isNotEmpty() && reason != "STOP") throw GeminiException("Gemini stopped early ($reason).")
            return candidate.optJSONObject("content") ?: JSONObject()
        }

        /** How long to wait before trying again, or null if trying again won't help. */
        fun retryDelay(reply: Reply, attempt: Int): Long? {
            if (reply.code != 429 && reply.code != 408 && reply.code < 500) return null
            // A used-up daily quota only comes back tomorrow.
            if ("PerDay" in reply.body) return null
            val details = error(reply)?.optJSONArray("details") ?: JSONArray()
            val asked = (0 until details.length())
                .firstNotNullOfOrNull { details.optJSONObject(it)?.optString("retryDelay")?.removeSuffix("s")?.toDoubleOrNull() }
                ?: return backoff(attempt)
            return maxOf((asked * 1000).toLong(), backoff(attempt)).takeIf { it <= MAX_WAIT_MS }
        }

        fun backoff(attempt: Int): Long = 1_000L shl attempt

        fun error(reply: Reply): JSONObject? = runCatching { JSONObject(reply.body).optJSONObject("error") }.getOrNull()

        fun errorMessage(reply: Reply): String =
            error(reply)?.optString("message").orEmpty().ifEmpty { "no details" }.lineSequence().first()

        fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { plain(get(it)) }

        fun plain(value: Any?): Any? = when (value) {
            JSONObject.NULL -> null
            is JSONObject -> value.toMap()
            is JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
            else -> value
        }
    }
}
