package com.surveyassistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.surveyassistant.R
import com.surveyassistant.analysis.PauseReason
import com.surveyassistant.analysis.QuestionType
import com.surveyassistant.data.Session

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF22D3EE),
            onPrimary = Color(0xFF04111F),
            secondary = Color(0xFF3B82F6),
            background = Color(0xFF0B1426),
            surface = Color(0xFF111C33),
            surfaceVariant = Color(0xFF1B2945)
        ),
        content = content
    )
}

private val content = TextStyle(textDirection = TextDirection.Content)

fun pauseText(reason: PauseReason) = when (reason) {
    PauseReason.MANUAL -> R.string.pause_manual
    PauseReason.CAPTCHA -> R.string.pause_captcha
    PauseReason.SENSITIVE -> R.string.pause_sensitive
    PauseReason.LOW_OCR -> R.string.pause_ocr
    PauseReason.INCOMPLETE -> R.string.pause_incomplete
    PauseReason.UNCERTAIN -> R.string.pause_uncertain
}

/** Shared by the floating panel and the answer generator screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantContent(
    onPick: () -> Unit,
    onRead: (() -> Unit)? = null,
    onStopCapture: (() -> Unit)? = null
) {
    val capturing by Session.captureActive.collectAsState()
    val s by Session.state.collectAsState()
    val context = LocalContext.current
    val copied = stringResource(R.string.copied)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        s.pause?.let {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF5B3A06))) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(stringResource(pauseText(it)), color = Color.White)
                    Button(onClick = { Session.resume() }) { Text(stringResource(R.string.resume)) }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val blocked = s.pause == PauseReason.CAPTCHA || s.pause == PauseReason.MANUAL
            if (onRead != null) {
                Button(onClick = onRead, enabled = !blocked) { Text(stringResource(R.string.read_screen)) }
            }
            OutlinedButton(onClick = onPick, enabled = !blocked) { Text(stringResource(R.string.pick)) }
            if (capturing && onStopCapture != null) {
                OutlinedButton(onClick = onStopCapture) { Text(stringResource(R.string.stop_capture)) }
            }
            if (s.pause == null) {
                OutlinedButton(onClick = { Session.pause() }) { Text(stringResource(R.string.pause)) }
            }
        }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        val a = s.analysis
        if (a == null) {
            Text(stringResource(R.string.no_screen))
            return@Column
        }
        if (s.pause == PauseReason.CAPTCHA || s.pause == PauseReason.SENSITIVE) return@Column

        OutlinedTextField(
            s.question, { Session.editQuestion(it) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.question)) }, textStyle = content
        )
        if (a.type == QuestionType.ATTENTION_CHECK || s.ai?.attentionCheck == true) {
            Text(stringResource(R.string.attention), color = MaterialTheme.colorScheme.primary)
            (s.ai?.instructions?.ifEmpty { null } ?: a.instructions).forEach {
                Text(it, style = content.merge(MaterialTheme.typography.titleMedium))
            }
        }
        s.ai?.explanation?.takeIf { it.isNotBlank() }?.let { Text(it, style = content) }

        val needsContext = (a.personal || s.ai?.needsUserInput == true) && s.userContext.isBlank()
        OutlinedTextField(
            s.userContext, { Session.editContext(it) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.context_hint)) }, textStyle = content
        )
        if (needsContext) Text(stringResource(R.string.context_needed))

        val ready = s.pause == null && !s.busy && s.question.isNotBlank()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { Session.askAi(context) }, enabled = ready) {
                Text(
                    stringResource(
                        if (s.busy) R.string.working
                        else if (s.userContext.isBlank()) R.string.ai_analyze
                        else R.string.generate
                    )
                )
            }
        }
        if (s.draft.isNotEmpty()) {
            OutlinedTextField(
                s.draft, { Session.editDraft(it) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.draft_label)) }, textStyle = content
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("draft", s.draft))
                    Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.copy)) }
                listOf(
                    "default" to R.string.regenerate, "shorter" to R.string.shorter,
                    "natural" to R.string.natural, "detailed" to R.string.detailed
                ).forEach { (style, label) ->
                    OutlinedButton(
                        onClick = { Session.askAi(context, style) },
                        enabled = ready && s.userContext.isNotBlank()
                    ) { Text(stringResource(label)) }
                }
            }
        }
        Text(stringResource(R.string.rules_note), style = MaterialTheme.typography.bodySmall)
    }
}
