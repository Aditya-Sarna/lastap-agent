package club.lasttap.agent.ui

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import club.lasttap.agent.LastTapApp
import club.lasttap.agent.voice.SpeechInput

class MainActivity : AppCompatActivity() {

    private lateinit var speech: SpeechInput

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as LastTapApp
        speech = SpeechInput(this)

        setContent {
            LastTapTheme {
                var showSettings by rememberSaveable { mutableStateOf(false) }
                BackHandler(enabled = showSettings) { showSettings = false }
                if (showSettings) {
                    SettingsScreen(app = app, onBack = { showSettings = false })
                } else {
                    HomeScreen(app = app, speech = speech, onOpenSettings = { showSettings = true })
                }
            }
        }
    }

    override fun onDestroy() {
        speech.stop()
        super.onDestroy()
    }
}
