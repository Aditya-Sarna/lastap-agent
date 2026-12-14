package club.lasttap.agent.llm

import club.lasttap.agent.core.Brain
import club.lasttap.agent.core.BrainRefusedException
import club.lasttap.agent.core.BrainSession
import club.lasttap.agent.core.ToolCall
import club.lasttap.agent.core.ToolResult
import club.lasttap.agent.core.ToolSpec
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.jvm.optionals.getOrNull

/** The models a user can pick in Settings. */
enum class ClaudeModel(val id: String, val supportsFallbacks: Boolean) {
    BEST("claude-opus-5-5", true),
    BALANCED("claude-sonnet-5-5", true),
    FASTEST("claude-haiku-5-5", false),
}

/** [Brain] backed by the Claude Messages API, using a manual tool-use loop. */
class ClaudeBrain(apiKey: String, private val model: ClaudeModel) : Brain {

    private val client: AnthropicClient = AnthropicOkHttpClient.builder().apiKey(apiKey).build()

    override fun start(system: String, tools: List<ToolSpec>, firstMessage: String): BrainSession {
        val params = MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(16_000L)
            .system(system)
            // Each step is a small decision: low effort keeps the phone responsive.
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
            // The system prompt, tools and earlier steps are re-sent every step; cache them.
            .cacheControl(BetaCacheControlEphemeral.builder().build())
            .apply { tools.forEach { addTool(it.toBetaTool()) } }
            .addUserMessage(firstMessage)
            .apply {
                if (model.supportsFallbacks) {
                    // If a safety classifier declines a step, retry on a fallback model instead of failing.
                    addBeta("server-side-fallback-2026-07-01")
                    putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
                }
            }

        return object : BrainSession {
            override suspend fun next(results: List<ToolResult>): List<ToolCall> = withContext(Dispatchers.IO) {
                if (results.isNotEmpty()) {
                    params.addUserMessageOfContentBlockParams(
                        results.map { r ->
                            BetaContentBlockParam.ofToolResult(
                                BetaToolResultBlockParam.builder()
                                    .toolUseId(r.callId)
                                    .content(r.text)
                                    .isError(r.isError)
                                    .build()
                            )
                        }
                    )
                }
                val response = client.beta().messages().create(params.build())
                if (response.stopReason().getOrNull() == BetaStopReason.REFUSAL) {
                    throw BrainRefusedException("Claude declined this step.")
                }
                params.addMessage(response)
                response.content().mapNotNull { it.toolUse().getOrNull() }.map { use ->
                    @Suppress("UNCHECKED_CAST")
                    val input = use._input().convert(Map::class.java) as? Map<String, Any?> ?: emptyMap()
                    ToolCall(use.id(), use.name(), input)
                }
            }
        }
    }

    private fun ToolSpec.toBetaTool(): BetaTool {
        @Suppress("UNCHECKED_CAST")
        val props = schema["properties"] as? Map<String, Any?> ?: emptyMap()
        @Suppress("UNCHECKED_CAST")
        val required = schema["required"] as? List<String> ?: emptyList()
        return BetaTool.builder()
            .name(name)
            .description(description)
            .inputSchema(
                BetaTool.InputSchema.builder()
                    .properties(
                        BetaTool.InputSchema.Properties.builder()
                            .apply { props.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) } }
                            .build()
                    )
                    .required(required)
                    .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                    .build()
            )
            .build()
    }
}
