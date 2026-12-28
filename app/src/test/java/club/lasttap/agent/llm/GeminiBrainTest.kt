package club.lasttap.agent.llm

import club.lasttap.agent.core.BrainRefusedException
import club.lasttap.agent.core.DealOrchestrator
import club.lasttap.agent.core.DealState
import club.lasttap.agent.core.FakeDevice
import club.lasttap.agent.core.Prompts
import club.lasttap.agent.core.ToolResult
import club.lasttap.agent.core.screen
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiBrainTest {

    /** Plays back fixed replies and records every request. */
    private class Server(private vararg val replies: () -> GeminiBrain.Reply, model: GeminiModel = GeminiModel.FASTEST) {
        val requests = mutableListOf<JSONObject>()
        val brain = GeminiBrain(model) { body ->
            requests += JSONObject(body)
            replies[requests.lastIndex]()
        }

        fun start() = brain.start("SYSTEM", Prompts.TOOLS, "FIRST")
    }

    private fun ok(vararg parts: String, finish: String = "STOP") = {
        GeminiBrain.Reply(
            200,
            """{"candidates":[{"content":{"role":"model","parts":[${parts.joinToString()}]},"finishReason":"$finish"}]}""",
        )
    }

    private fun failure(code: Int, message: String, details: String = "") =
        { GeminiBrain.Reply(code, """{"error":{"code":$code,"message":"$message","details":[$details]}}""") }

    private fun call(name: String, args: String = "{}", id: String? = "id-$name", signature: String? = null): String {
        val idField = id?.let { """"id":"$it",""" }.orEmpty()
        val signed = signature?.let { ""","thoughtSignature":"$it"""" }.orEmpty()
        return """{"functionCall":{$idField"name":"$name","args":$args}$signed}"""
    }

    private suspend fun messageOf(block: suspend () -> Unit): String {
        try {
            block()
        } catch (e: Exception) {
            return "${e.javaClass.simpleName}: ${e.message}"
        }
        fail("Expected an exception")
        return ""
    }

    @Test
    fun `sends the prompt and every tool`() = runTest {
        val server = Server(ok(call("press_back")))
        server.start().next(emptyList())

        val request = server.requests.single()
        assertEquals("SYSTEM", request.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"))
        val first = request.getJSONArray("contents").getJSONObject(0)
        assertEquals("user", first.getString("role"))
        assertEquals("FIRST", first.getJSONArray("parts").getJSONObject(0).getString("text"))
        assertEquals("ANY", request.getJSONObject("toolConfig").getJSONObject("functionCallingConfig").getString("mode"))

        val tools = request.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
            .let { all -> (0 until all.length()).map { all.getJSONObject(it) } }.associateBy { it.getString("name") }
        assertEquals(Prompts.TOOLS.map { it.name }.toSet(), tools.keys)
        assertFalse("a tool without parameters has no schema", tools.getValue("press_back").has("parametersJsonSchema"))
        val option = tools.getValue("report_options").getJSONObject("parametersJsonSchema")
            .getJSONObject("properties").getJSONObject("options").getJSONObject("items").getJSONObject("properties")
        assertTrue(JSONArray(listOf("integer", "null")).similar(option.getJSONObject("eta_minutes").getJSONArray("type")))
    }

    @Test
    fun `each model uses its own thinking level`() = runTest {
        for ((model, level) in listOf(GeminiModel.FASTEST to "minimal", GeminiModel.SMARTER to "low")) {
            val server = Server(ok(call("press_back")), model = model)
            server.start().next(emptyList())
            val config = server.requests.single().getJSONObject("generationConfig").getJSONObject("thinkingConfig")
            assertEquals(level, config.getString("thinkingLevel"))
        }
    }

    @Test
    fun `reads tool calls with nested and null arguments`() = runTest {
        val args = """{"options":[{"name":"Auto","price_inr":142.5,"eta_minutes":null,"note":"Surge"}]}"""
        val calls = Server(ok("""{"text":"Prices are visible."}""", call("report_options", args))).start().next(emptyList())

        val option = (calls.single().input["options"] as List<*>).single() as Map<*, *>
        assertEquals("Auto", option["name"])
        assertEquals(142.5, (option["price_inr"] as Number).toDouble(), 0.0)
        assertTrue("eta_minutes" in option && option["eta_minutes"] == null)
    }

    @Test
    fun `returns the model turn untouched and answers each call by id and name`() = runTest {
        val tap = call("tap", """{"id":3}""", id = "a1", signature = "c2ln/bmF0dXJl+w==")
        val back = call("press_back", id = "b2")
        val server = Server(ok(tap, back), ok(call("finish")))
        val session = server.start()

        val calls = session.next(emptyList())
        assertEquals(listOf("tap" to mapOf("id" to 3), "press_back" to emptyMap()), calls.map { it.name to it.input })
        session.next(listOf(ToolResult(calls[0].id, "Tapped."), ToolResult(calls[1].id, "Back did nothing.", isError = true)))

        val contents = server.requests[1].getJSONArray("contents")
        assertEquals(3, contents.length())
        assertTrue(JSONObject("""{"role":"model","parts":[$tap,$back]}""").similar(contents.getJSONObject(1)))
        val results = """{"role":"user","parts":[
            {"functionResponse":{"id":"a1","name":"tap","response":{"result":"Tapped."}}},
            {"functionResponse":{"id":"b2","name":"press_back","response":{"error":"Back did nothing."}}}]}"""
        assertTrue(JSONObject(results).similar(contents.getJSONObject(2)))
    }

    @Test
    fun `calls with a missing id are kept apart and get matching results`() = runTest {
        val server = Server(ok(call("scroll", id = null), call("press_back", id = "call_0")), ok(call("finish")))
        val session = server.start()
        val calls = session.next(emptyList())
        assertEquals(2, calls.map { it.id }.toSet().size)
        session.next(calls.map { ToolResult(it.id, it.name) })

        val parts = server.requests[1].getJSONArray("contents").getJSONObject(2).getJSONArray("parts")
        val replies = (0..1).map { parts.getJSONObject(it).getJSONObject("functionResponse") }
        assertEquals(listOf("scroll", "press_back"), replies.map { it.getString("name") })
        assertFalse(replies[0].has("id"))
        assertEquals("call_0", replies[1].getString("id"))
    }

    @Test
    fun `safety blocks are refusals`() = runTest {
        val prompt = { GeminiBrain.Reply(200, """{"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"}}""") }
        for (reply in listOf(prompt, ok(finish = "SAFETY"), ok(call("tap"), finish = "SPII"))) {
            try {
                Server(reply).start().next(emptyList())
                fail("Expected a refusal")
            } catch (e: BrainRefusedException) {
                assertTrue(e.message!!.startsWith("Gemini declined"))
            }
        }
    }

    @Test
    fun `other early stops are errors, not refusals`() = runTest {
        val message = messageOf { Server(ok(finish = "MAX_TOKENS")).start().next(emptyList()) }
        assertEquals("GeminiException: Gemini stopped early (MAX_TOKENS).", message)
    }

    @Test
    fun `an answer without parts has no calls`() = runTest {
        val empty = { GeminiBrain.Reply(200, """{"candidates":[{"content":{"role":"model"},"finishReason":"STOP"}]}""") }
        assertTrue(Server(empty).start().next(emptyList()).isEmpty())
    }

    @Test
    fun `a bad key fails at once with Google's message`() = runTest {
        val server = Server(failure(400, "API key not valid. Please pass a valid API key."))
        val message = messageOf { server.start().next(emptyList()) }
        assertEquals("GeminiException: Gemini error 400: API key not valid. Please pass a valid API key.", message)
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `waits as long as a rate limit asks, then carries on`() = runTest {
        val limit = failure(429, "Quota exceeded.", """{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"12.5s"}""")
        val server = Server(limit, ok(call("press_back")))
        assertEquals("press_back", server.start().next(emptyList()).single().name)
        assertEquals(12_500L, currentTime)
    }

    @Test
    fun `retries server and network errors, but not forever`() = runTest {
        val offline = { throw IOException("offline") }
        val server = Server(offline, { GeminiBrain.Reply(502, "<html>") }, offline, failure(503, "Overloaded."))
        val message = messageOf { server.start().next(emptyList()) }
        assertEquals("GeminiException: Gemini error 503: Overloaded.", message)
        assertEquals(1_000L + 2_000L + 4_000L, currentTime)
    }

    @Test
    fun `does not wait for a daily quota or a very long delay`() = runTest {
        val daily = """{"violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]},{"retryDelay":"5s"}"""
        for (details in listOf(daily, """{"retryDelay":"3600s"}""")) {
            val server = Server(failure(429, "Quota exceeded.", details))
            assertEquals("GeminiException: Gemini error 429: Quota exceeded.", messageOf { server.start().next(emptyList()) })
            assertEquals(1, server.requests.size)
        }
    }

    @Test
    fun `compares cabs across every app`() = runTest {
        fun prices(name: String, price: Int) =
            call("report_options", """{"options":[{"name":"$name","price_inr":$price,"eta_minutes":4,"note":null}]}""", signature = "sig")
        val done = ok(call("finish", """{"status":"done","message":"ok"}"""))
        val server = Server(
            ok(call("tap", """{"id":0}""", signature = "sig")), ok(prices("Go", 210)), done,
            ok(prices("Mini", 190)), done,
            ok(prices("Auto", 142)), done,
        )
        val device = FakeDevice(mutableListOf(screen("Where to?", "Go ₹210")))
        val deals = DealOrchestrator(this, { device }, { server.brain })

        deals.compare("cheapest cab to the airport")
        advanceUntilIdle()

        val results = deals.state.value as DealState.Results
        assertEquals(listOf("Rapido" to 142.0, "Ola" to 190.0, "Uber" to 210.0), results.options.map { it.app to it.priceInr })
        assertEquals(listOf("Uber", "Ola", "Rapido"), device.launched)
    }
}
