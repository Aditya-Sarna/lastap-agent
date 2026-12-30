package club.lasttap.agent

import android.app.Application
import club.lasttap.agent.core.Brain
import club.lasttap.agent.core.DealOrchestrator
import club.lasttap.agent.data.Settings
import club.lasttap.agent.device.AgentAccessibilityService
import club.lasttap.agent.llm.ClaudeBrain
import club.lasttap.agent.llm.GeminiBrain
import club.lasttap.agent.llm.LlmProvider
import club.lasttap.agent.voice.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Wires the app together. One orchestrator lives here so work survives switching between apps. */
class LastTapApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var settings: Settings
        private set
    lateinit var orchestrator: DealOrchestrator
        private set
    lateinit var speaker: Speaker
        private set

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        orchestrator = DealOrchestrator(
            scope = scope,
            device = { AgentAccessibilityService.device() },
            brain = ::brain,
        )
        speaker = Speaker(this, settings, orchestrator, scope)
    }

    private suspend fun brain(): Brain? {
        val user = settings.current()
        val key = settings.apiKey(user.provider) ?: return null
        return when (user.provider) {
            LlmProvider.CLAUDE -> ClaudeBrain(key, user.model)
            LlmProvider.GEMINI -> GeminiBrain(key, user.geminiModel)
        }
    }
}
