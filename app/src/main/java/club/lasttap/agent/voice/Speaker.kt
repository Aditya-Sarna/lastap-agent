package club.lasttap.agent.voice

import android.content.Context
import android.content.res.Configuration
import android.speech.tts.TextToSpeech
import club.lasttap.agent.R
import club.lasttap.agent.core.AppProgress
import club.lasttap.agent.core.DealOrchestrator
import club.lasttap.agent.core.DealState
import club.lasttap.agent.data.Language
import club.lasttap.agent.data.Settings
import club.lasttap.agent.ui.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

/** Speaks progress and results out loud, in the user's language. */
class Speaker(
    private val context: Context,
    private val settings: Settings,
    orchestrator: DealOrchestrator,
    scope: CoroutineScope,
) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var language = Language.ENGLISH
    private var lastSpoken: String? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            applyLanguage()
        }
        scope.launch { settings.flow.collect { language = it.language; applyLanguage() } }
        scope.launch { orchestrator.state.collect(::onState) }
    }

    private fun applyLanguage() {
        if (ready) tts?.language = Locale.forLanguageTag(language.speechTag)
    }

    private fun strings(): Context {
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language.tag)) }
        return context.createConfigurationContext(config)
    }

    private fun onState(state: DealState) {
        val s = strings()
        val line = when (state) {
            is DealState.Comparing -> state.apps.firstOrNull { it.status == AppProgress.Status.WORKING }
                ?.let { s.getString(R.string.say_checking, it.app.name) }
            is DealState.Results -> s.getString(
                R.string.say_cheapest, state.cheapest.app, state.cheapest.name, state.cheapest.priceInr.toInt(),
            )
            is DealState.Preparing -> s.getString(R.string.say_preparing, state.option.app)
            is DealState.Ready -> s.getString(R.string.say_ready, state.option.app)
            is DealState.Error -> Words.error(s, state)
            DealState.Idle -> null
        }
        if (line != null && line != lastSpoken) {
            lastSpoken = line
            if (ready) tts?.speak(line, TextToSpeech.QUEUE_FLUSH, null, line.hashCode().toString())
        }
        if (state is DealState.Idle) lastSpoken = null
    }

    fun stop() = tts?.stop()
}
