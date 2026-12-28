package club.lasttap.agent.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import club.lasttap.agent.BuildConfig
import club.lasttap.agent.R
import club.lasttap.agent.LastTapApp
import club.lasttap.agent.data.Language
import club.lasttap.agent.data.UserSettings
import club.lasttap.agent.device.AgentAccessibilityService
import club.lasttap.agent.llm.ClaudeModel
import club.lasttap.agent.llm.GeminiModel
import club.lasttap.agent.llm.LlmProvider
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: LastTapApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by app.settings.flow.collectAsState(initial = UserSettings())
    val serviceOn by AgentAccessibilityService.running.collectAsState()

    val provider = settings.provider
    val providerName = stringResource(if (provider == LlmProvider.GEMINI) R.string.provider_gemini else R.string.provider_claude)

    // A key typed for one provider must never be saved for the other.
    var key by remember(provider) { mutableStateOf("") }
    var showKey by remember(provider) { mutableStateOf(false) }
    var saved by remember(provider) { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section(stringResource(R.string.provider))
            Column(Modifier.selectableGroup()) {
                LlmProvider.entries.forEach { p ->
                    val (title, body) = when (p) {
                        LlmProvider.CLAUDE -> R.string.provider_claude to R.string.provider_claude_body
                        LlmProvider.GEMINI -> R.string.provider_gemini to R.string.provider_gemini_body
                    }
                    Choice(
                        selected = provider == p,
                        title = stringResource(title),
                        body = stringResource(body),
                        onClick = { scope.launch { app.settings.setProvider(p) } },
                    )
                }
            }

            HorizontalDivider()
            Section(stringResource(R.string.api_key, providerName))
            Text(
                stringResource(if (settings.hasApiKey) R.string.api_key_saved else R.string.api_key_missing),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = key,
                onValueChange = { key = it; saved = false },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.api_key_label)) },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(if (showKey) R.string.hide else R.string.show),
                        )
                    }
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { scope.launch { app.settings.setApiKey(provider, key); key = ""; saved = true } }, enabled = key.isNotBlank()) {
                    Text(stringResource(R.string.save))
                }
                if (settings.hasApiKey) {
                    OutlinedButton(onClick = { scope.launch { app.settings.setApiKey(provider, "") } }) { Text(stringResource(R.string.remove)) }
                }
                if (saved) Text(stringResource(R.string.saved), color = SavingsGreen)
            }
            val (keyUrl, getKey) = when (provider) {
                LlmProvider.CLAUDE -> "https://console.anthropic.com/" to R.string.get_key_claude
                LlmProvider.GEMINI -> "https://aistudio.google.com/apikey" to R.string.get_key_gemini
            }
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(keyUrl))) }) {
                Text(stringResource(getKey))
            }
            Text(stringResource(R.string.api_key_note, providerName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            HorizontalDivider()
            Section(stringResource(R.string.model))
            Column(Modifier.selectableGroup()) {
                when (provider) {
                    LlmProvider.CLAUDE -> ClaudeModel.entries.forEach { m ->
                        val (title, body) = when (m) {
                            ClaudeModel.BEST -> R.string.model_best to R.string.model_best_body
                            ClaudeModel.BALANCED -> R.string.model_balanced to R.string.model_balanced_body
                            ClaudeModel.FASTEST -> R.string.model_fastest to R.string.model_fastest_body
                        }
                        Choice(
                            selected = settings.model == m,
                            title = stringResource(title),
                            body = stringResource(body),
                            onClick = { scope.launch { app.settings.setModel(m) } },
                        )
                    }
                    LlmProvider.GEMINI -> GeminiModel.entries.forEach { m ->
                        val (title, body) = when (m) {
                            GeminiModel.FASTEST -> R.string.model_fastest to R.string.gemini_fastest_body
                            GeminiModel.SMARTER -> R.string.gemini_smarter to R.string.gemini_smarter_body
                        }
                        Choice(
                            selected = settings.geminiModel == m,
                            title = stringResource(title),
                            body = stringResource(body),
                            onClick = { scope.launch { app.settings.setGeminiModel(m) } },
                        )
                    }
                }
            }

            HorizontalDivider()
            Section(stringResource(R.string.language))
            Column(Modifier.selectableGroup()) {
                Language.entries.forEach { lang ->
                    Choice(
                        selected = settings.language == lang,
                        title = stringResource(if (lang == Language.HINDI) R.string.language_hindi else R.string.language_english),
                        body = null,
                        onClick = {
                            scope.launch { app.settings.setLanguage(lang) }
                            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang.tag))
                        },
                    )
                }
            }

            HorizontalDivider()
            Section(stringResource(R.string.accessibility))
            Text(stringResource(if (serviceOn) R.string.service_on else R.string.service_off))
            OutlinedButton(onClick = { context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                Text(stringResource(R.string.open_accessibility))
            }

            HorizontalDivider()
            Section(stringResource(R.string.about))
            Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Aditya-Sarna/lastap-agent"))) }) {
                Text(stringResource(R.string.source_code))
            }
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Choice(selected: Boolean, title: String, body: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            body?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
