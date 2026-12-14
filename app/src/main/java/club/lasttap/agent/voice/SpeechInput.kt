package club.lasttap.agent.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Wraps Android speech recognition. Must be used from the main thread. */
class SpeechInput(private val context: Context) {

    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening

    private val _partial = MutableStateFlow("")
    val partial: StateFlow<String> = _partial

    private var recognizer: SpeechRecognizer? = null

    val isAvailable: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(languageTag: String, onResult: (String) -> Unit, onError: () -> Unit) {
        stop()
        _partial.value = ""
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { _listening.value = true }
                override fun onResults(results: Bundle?) {
                    _listening.value = false
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        ?.let(onResult) ?: onError()
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        ?.let { _partial.value = it }
                }
                override fun onError(error: Int) { _listening.value = false; onError() }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            })
        }
    }

    fun stop() {
        recognizer?.destroy()
        recognizer = null
        _listening.value = false
    }
}

/** "Yes" in the languages LastTap speaks, for confirming the cheapest option by voice. */
object Confirm {
    private val yes = Regex("""(?i)^\s*(yes|yeah|yep|ok|okay|sure|go ahead|do it|haan|ha|han|ji|theek hai|thik hai|हाँ|हां|जी|ठीक है)(?=$|[\s,.!?।])""")
    fun isYes(text: String) = yes.containsMatchIn(text)
}
