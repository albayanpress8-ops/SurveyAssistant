package com.surveyassistant.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.surveyassistant.R
import com.surveyassistant.ai.BackendClient
import com.surveyassistant.data.Prefs
import com.surveyassistant.data.Session
import com.surveyassistant.overlay.OverlayService
import com.surveyassistant.overlay.PickActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class Screen { HOME, DETAILS, GENERATOR, SETTINGS }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
                BackHandler(screen != Screen.HOME) { screen = Screen.HOME }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (screen != Screen.HOME) {
                            TextButton(onClick = { screen = Screen.HOME }) {
                                Text(stringResource(R.string.home))
                            }
                        }
                        when (screen) {
                            Screen.HOME -> Home { screen = it }
                            Screen.DETAILS -> Details()
                            Screen.GENERATOR -> AssistantContent(onPick = { PickActivity.open(this@MainActivity) })
                            Screen.SETTINGS -> SettingsScreen()
                        }
                    }
                }
            }
        }
    }
}

private fun openOverlaySettings(context: android.content.Context) = context.startActivity(
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
)

@Composable
private fun Home(go: (Screen) -> Unit) {
    val context = LocalContext.current
    val running by Session.overlayRunning.collectAsState()
    val capturing by Session.captureActive.collectAsState()
    var needPermission by remember { mutableStateOf(false) }

    fun start() = ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }

    Column(
        Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(painterResource(R.drawable.ic_logo), null, Modifier.size(96.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = {
            needPermission = false
            if (running) {
                context.stopService(Intent(context, OverlayService::class.java))
            } else if (!Settings.canDrawOverlays(context)) {
                needPermission = true
                openOverlaySettings(context)
            } else if (Build.VERSION.SDK_INT >= 33) {
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                start()
            }
        }) { Text(stringResource(if (running) R.string.stop else R.string.start)) }
        if (needPermission) Text(stringResource(R.string.need_overlay))
        Card {
            Text(
                stringResource(if (capturing) R.string.capture_on else R.string.capture_status),
                Modifier.padding(16.dp)
            )
        }
        listOf(
            Screen.GENERATOR to R.string.generator,
            Screen.DETAILS to R.string.details,
            Screen.SETTINGS to R.string.settings
        ).forEach { (target, label) ->
            OutlinedButton(onClick = { go(target) }, Modifier.fillMaxWidth()) { Text(stringResource(label)) }
        }
    }
}

@Composable
private fun Details() {
    val s by Session.state.collectAsState()
    val a = s.analysis
    if (a == null) {
        Text(stringResource(R.string.no_screen))
        return
    }
    s.pause?.let { Text(stringResource(pauseText(it)), color = MaterialTheme.colorScheme.error) }
    Text(s.question, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.type_label, s.ai?.questionType ?: a.type.name.lowercase()))
    s.ai?.let { Text(stringResource(R.string.confidence_label, (it.confidence * 100).toInt())) }

    @Composable
    fun section(title: Int, items: List<String>) {
        if (items.isEmpty()) return
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(title), color = MaterialTheme.colorScheme.primary)
                items.forEach { Text(it) }
            }
        }
    }
    section(R.string.choices_label, s.ai?.answerChoices?.ifEmpty { null } ?: a.choices)
    section(R.string.instructions_label, s.ai?.instructions?.ifEmpty { null } ?: a.instructions)
    section(R.string.explanation_label, listOfNotNull(s.ai?.explanation?.ifBlank { null }, s.ai?.pauseReason?.ifBlank { null }))
}

@Composable
private fun SettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var url by rememberSaveable { mutableStateOf(prefs.backendUrl) }
    var token by remember { mutableStateOf(prefs.token) }
    var lowOcr by remember { mutableStateOf(prefs.pauseOnLowOcr) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val connected = stringResource(R.string.connected)
    val network = stringResource(R.string.err_network)

    OutlinedTextField(
        url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.backend_url)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
    )
    OutlinedTextField(
        token, { token = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.token)) },
        visualTransformation = PasswordVisualTransformation()
    )
    Button(onClick = {
        prefs.backendUrl = url
        prefs.token = token
        status = "…"
        scope.launch {
            status = try {
                BackendClient(prefs.backendUrl, prefs.token).health()
                connected
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                network + " " + (e.message ?: "")
            }
        }
    }) { Text(stringResource(R.string.save_test)) }
    Text(status)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.low_ocr_setting), Modifier.weight(1f))
        Switch(lowOcr, { lowOcr = it; prefs.pauseOnLowOcr = it })
    }
    OutlinedButton(onClick = { openOverlaySettings(context) }) {
        Text(stringResource(R.string.overlay_permission))
    }
    OutlinedButton(onClick = {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }) { Text(stringResource(R.string.battery)) }
    Text(stringResource(R.string.battery_hint))
    Text(stringResource(R.string.language_hint))
    Text(stringResource(R.string.capture_status))
    Text(stringResource(R.string.privacy))
    Button(onClick = { Session.clear() }) { Text(stringResource(R.string.clear)) }
}
