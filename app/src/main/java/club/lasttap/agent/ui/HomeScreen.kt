package club.lasttap.agent.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import club.lasttap.agent.R
import club.lasttap.agent.LastTapApp
import club.lasttap.agent.core.AppProgress
import club.lasttap.agent.core.DealState
import club.lasttap.agent.core.ErrorReason
import club.lasttap.agent.core.Option
import club.lasttap.agent.data.UserSettings
import club.lasttap.agent.device.AgentAccessibilityService
import club.lasttap.agent.voice.Confirm
import club.lasttap.agent.voice.SpeechInput

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(app: LastTapApp, speech: SpeechInput, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val orchestrator = app.orchestrator
    val state by orchestrator.state.collectAsState()
    val log by orchestrator.log.collectAsState()
    val settings by app.settings.flow.collectAsState(initial = UserSettings())
    val serviceOn by AgentAccessibilityService.running.collectAsState()
    val listening by speech.listening.collectAsState()
    val partial by speech.partial.collectAsState()

    var input by rememberSaveable { mutableStateOf("") }
    var hint by remember { mutableStateOf<String?>(null) }
    val didNotHear = stringResource(R.string.did_not_hear)
    val noSpeech = stringResource(R.string.no_speech)

    fun submit(text: String) {
        hint = null
        val current = orchestrator.state.value
        if (current is DealState.Results && Confirm.isYes(text)) {
            orchestrator.prepare(current.command, current.cheapest)
        } else if (text.isNotBlank()) {
            input = text
            orchestrator.compare(text)
        }
    }

    fun listen() {
        if (!speech.isAvailable) { hint = noSpeech; return }
        speech.start(settings.language.speechTag, onResult = ::submit, onError = { hint = didNotHear })
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen()
    }
    val openAccessibility = { context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!settings.hasApiKey || !serviceOn) {
                SetupCard(settings.hasApiKey, serviceOn, onOpenSettings, openAccessibility)
            }

            Text(stringResource(R.string.headline), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.promise),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            MicButton(
                listening = listening,
                enabled = !orchestrator.isBusy,
                onClick = {
                    if (listening) speech.stop()
                    else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
                    else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                },
            )
            if (listening && partial.isNotBlank()) {
                Text("“$partial”", style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            hint?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.input_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit(input) }),
                trailingIcon = {
                    IconButton(onClick = { submit(input) }, enabled = input.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.find_cheapest))
                    }
                },
            )

            if (state is DealState.Idle) Examples(onPick = ::submit)

            when (val s = state) {
                is DealState.Comparing -> ComparingCard(s, onStop = orchestrator::cancel)
                is DealState.Results -> ResultsSection(s, onChoose = { orchestrator.prepare(s.command, it) })
                is DealState.Preparing -> PreparingCard(s, onStop = orchestrator::cancel)
                is DealState.Ready -> ReadyCard(s, onDone = orchestrator::reset)
                is DealState.Error -> ErrorCard(
                    s,
                    onRetry = { if (input.isNotBlank()) submit(input) },
                    onFix = {
                        when (s.reason) {
                            ErrorReason.SERVICE_OFF -> openAccessibility()
                            ErrorReason.NO_API_KEY -> onOpenSettings()
                            else -> {}
                        }
                    },
                )
                DealState.Idle -> {}
            }

            if (log.isNotEmpty()) ActivityLog(log)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.privacy_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SetupCard(hasKey: Boolean, serviceOn: Boolean, onOpenSettings: () -> Unit, onOpenAccessibility: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.titleMedium)
            SetupRow(done = hasKey, label = stringResource(R.string.setup_key), action = stringResource(R.string.add), onClick = onOpenSettings)
            SetupRow(done = serviceOn, label = stringResource(R.string.setup_service), action = stringResource(R.string.turn_on), onClick = onOpenAccessibility)
        }
    }
}

@Composable
private fun SetupRow(done: Boolean, label: String, action: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (done) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
            contentDescription = null,
            tint = if (done) SavingsGreen else MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Spacer(Modifier.width(8.dp))
        Text(label, modifier = Modifier.weight(1f))
        if (!done) TextButton(onClick = onClick) { Text(action) }
    }
}

@Composable
private fun MicButton(listening: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (listening) 1.12f else 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "scale",
    )
    val description = stringResource(if (listening) R.string.stop_listening else R.string.speak)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            shadowElevation = 6.dp,
            modifier = Modifier
                .size(104.dp)
                .scale(scale)
                .semantics { contentDescription = description },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Examples(onPick: (String) -> Unit) {
    val examples = listOf(
        stringResource(R.string.example_cab),
        stringResource(R.string.example_food),
        stringResource(R.string.example_station),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        examples.forEach { AssistChip(onClick = { onPick(it) }, label = { Text(it) }) }
    }
}

@Composable
private fun ComparingCard(state: DealState.Comparing, onStop: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.comparing), style = MaterialTheme.typography.titleMedium)
            state.apps.forEach { AppRow(it) }
            OutlinedButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
        }
    }
}

@Composable
private fun AppRow(p: AppProgress) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            when (p.status) {
                AppProgress.Status.WORKING -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                AppProgress.Status.DONE -> Icon(Icons.Default.CheckCircle, null, tint = SavingsGreen)
                AppProgress.Status.FAILED -> Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                AppProgress.Status.SKIPPED -> Icon(Icons.Default.Block, null, tint = MaterialTheme.colorScheme.outline)
                AppProgress.Status.WAITING -> Icon(Icons.Default.Schedule, null, tint = MaterialTheme.colorScheme.outline)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(p.app.name, style = MaterialTheme.typography.bodyLarge)
            val detail = when (p.status) {
                AppProgress.Status.DONE -> stringResource(R.string.found_n, p.found)
                AppProgress.Status.SKIPPED -> stringResource(R.string.not_installed)
                else -> p.detail
            }
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ResultsSection(state: DealState.Results, onChoose: (Option) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.cheapest_is, Words.price(state.cheapest.priceInr), state.cheapest.app),
            style = MaterialTheme.typography.titleLarge,
        )
        if (state.savings > 0) {
            Text(
                stringResource(R.string.saves, Words.price(state.savings.toDouble())),
                color = SavingsGreen,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        state.options.forEachIndexed { i, option -> OptionCard(option, cheapest = i == 0, onChoose = { onChoose(option) }) }
        state.apps.filter { it.status == AppProgress.Status.FAILED }.forEach {
            Text(
                "${it.app.name}: ${it.detail}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(stringResource(R.string.say_yes_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun OptionCard(option: Option, cheapest: Boolean, onChoose: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (cheapest) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.cardColors(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (cheapest) {
                    Text(
                        stringResource(R.string.cheapest_badge),
                        style = MaterialTheme.typography.labelMedium,
                        color = SavingsGreen,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text("${option.app} · ${option.name}", style = MaterialTheme.typography.titleMedium)
                val extra = listOfNotNull(option.etaMinutes?.let { stringResource(R.string.minutes, it) }, option.note)
                if (extra.isNotEmpty()) {
                    Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(Words.price(option.priceInr), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (cheapest) Button(onClick = onChoose) { Text(stringResource(R.string.set_it_up)) }
                else FilledTonalButton(onClick = onChoose) { Text(stringResource(R.string.set_it_up)) }
            }
        }
    }
}

@Composable
private fun PreparingCard(state: DealState.Preparing, onStop: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.preparing, state.option.app, state.option.name), Modifier.weight(1f))
            TextButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
        }
    }
}

@Composable
private fun ReadyCard(state: DealState.Ready, onDone: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null, tint = SavingsGreen)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ready_title, state.option.app), style = MaterialTheme.typography.titleMedium)
            }
            Text(stringResource(R.string.ready_body))
            if (state.message.isNotBlank()) Text(state.message, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onDone) { Text(stringResource(R.string.done)) }
        }
    }
}

@Composable
private fun ErrorCard(state: DealState.Error, onRetry: () -> Unit, onFix: () -> Unit) {
    val context = LocalContext.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(Words.error(context, state), color = MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state.reason) {
                    ErrorReason.SERVICE_OFF -> Button(onClick = onFix) { Text(stringResource(R.string.turn_on)) }
                    ErrorReason.NO_API_KEY -> Button(onClick = onFix) { Text(stringResource(R.string.add)) }
                    else -> OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.try_again)) }
                }
            }
        }
    }
}

@Composable
private fun ActivityLog(lines: List<String>) {
    var open by rememberSaveable { mutableStateOf(false) }
    var copied by remember(lines.size) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.activity, lines.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (copied) {
                    Text(stringResource(R.string.copied), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = {
                    clipboard.setText(AnnotatedString(lines.joinToString("\n")))
                    copied = true
                }) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.copy_log),
                    )
                }
                IconButton(onClick = { open = !open }) {
                    Icon(
                        if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = stringResource(if (open) R.string.hide else R.string.show),
                    )
                }
            }
            AnimatedVisibility(open) {
                Column {
                    HorizontalDivider()
                    lines.takeLast(80).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            }
        }
    }
}
