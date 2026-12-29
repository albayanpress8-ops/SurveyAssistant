package com.surveyassistant.data

import android.content.Context
import com.surveyassistant.R
import com.surveyassistant.ai.AiResult
import com.surveyassistant.ai.BackendClient
import com.surveyassistant.ai.BackendException
import com.surveyassistant.analysis.Analysis
import com.surveyassistant.analysis.Analyzer
import com.surveyassistant.analysis.PauseReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class UiState(
    val analysis: Analysis? = null,
    val question: String = "",
    val userContext: String = "",
    val draft: String = "",
    val ai: AiResult? = null,
    val pause: PauseReason? = null,
    val busy: Boolean = false,
    val error: String? = null
)

/** One in-memory session shared by the app screens and the floating panel. */
object Session {
    val state = MutableStateFlow(UiState())
    val pickerOpen = MutableStateFlow(false)
    val overlayRunning = MutableStateFlow(false)
    val captureActive = MutableStateFlow(false)
    private val scope = MainScope()
    private var job: Job? = null

    fun onScreenText(context: Context, text: String, ocrConfidence: Float) {
        if (state.value.pause.blocksInput()) return
        job?.cancel()
        val a = Analyzer.analyze(text)
        val weak = Prefs(context).pauseOnLowOcr && ocrConfidence < 0.6f
        val pause = a.pause ?: if (weak) PauseReason.LOW_OCR else null
        state.value = UiState(analysis = a, question = a.question, pause = pause)
    }

    private fun PauseReason?.blocksInput() =
        this == PauseReason.CAPTCHA || this == PauseReason.MANUAL

    fun pause() {
        job?.cancel()
        state.update { it.copy(pause = PauseReason.MANUAL, busy = false) }
    }

    /** Only ever called from an explicit Resume button. */
    fun resume() {
        state.update {
            if (it.pause == PauseReason.CAPTCHA || it.pause == PauseReason.SENSITIVE) UiState()
            else it.copy(pause = null)
        }
    }

    fun clear() {
        job?.cancel()
        state.value = UiState()
    }

    fun fail(message: String) = state.update { it.copy(error = message, busy = false) }

    fun editQuestion(v: String) = state.update { it.copy(question = v, ai = null, draft = "") }
    fun editContext(v: String) = state.update { it.copy(userContext = v) }
    fun editDraft(v: String) = state.update { it.copy(draft = v) }

    /** style: default, shorter, natural or detailed. */
    fun askAi(context: Context, style: String = "default") {
        val s = state.value
        if (s.pause != null || s.busy) return
        val analysis = s.analysis ?: return
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (!prefs.backendUrl.startsWith("https://") || prefs.token.isBlank()) {
            fail(app.getString(R.string.err_setup))
            return
        }
        // Re-check what the person typed: nothing sensitive leaves the phone.
        val check = Analyzer.analyze(s.question + "\n" + s.userContext)
        if (check.pause == PauseReason.CAPTCHA || check.pause == PauseReason.SENSITIVE) {
            state.update { it.copy(pause = check.pause) }
            return
        }
        state.update { it.copy(busy = true, error = null) }
        job = scope.launch {
            try {
                val result = BackendClient(prefs.backendUrl, prefs.token).analyze(
                    question = Analyzer.redact(s.question),
                    screenText = analysis.cleanText,
                    userContext = Analyzer.redact(s.userContext),
                    style = style,
                    previousDraft = Analyzer.redact(s.draft)
                )
                state.update {
                    val pause = when {
                        result.pauseRequired -> PauseReason.UNCERTAIN
                        result.confidence < 0.5 -> PauseReason.UNCERTAIN
                        else -> null
                    }
                    it.copy(
                        busy = false, ai = result, pause = pause,
                        draft = result.suggestedAnswer.ifBlank { it.draft }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackendException) {
                fail(app.getString(R.string.err_server, e.message))
            } catch (e: IOException) {
                fail(app.getString(R.string.err_network))
            } catch (e: Exception) {
                fail(app.getString(R.string.err_server, "bad response"))
            }
        }
    }
}
