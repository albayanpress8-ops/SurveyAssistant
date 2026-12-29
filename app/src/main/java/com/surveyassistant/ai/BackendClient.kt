package com.surveyassistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class AiResult(
    val questionType: String,
    val instructions: List<String>,
    val answerChoices: List<String>,
    val attentionCheck: Boolean,
    val explanation: String,
    val suggestedAnswer: String,
    val confidence: Double,
    val needsUserInput: Boolean,
    val pauseRequired: Boolean,
    val pauseReason: String
)

class BackendException(message: String) : Exception(message)

class BackendClient(private val baseUrl: String, private val token: String) {

    suspend fun health() {
        request("/health", null)
    }

    suspend fun analyze(
        question: String, screenText: String, userContext: String, style: String, previousDraft: String
    ): AiResult {
        val body = JSONObject()
            .put("question", question.take(1000))
            .put("screen_text", screenText.take(4000))
            .put("user_context", userContext.take(1500))
            .put("style", style)
            .put("previous_draft", previousDraft.take(1500))
        return parse(request("/analyze", body.toString()))
    }

    private fun parse(j: JSONObject): AiResult {
        fun list(key: String): List<String> {
            val a = j.optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).map { a.optString(it) }
        }
        val attention = j.optJSONObject("attention_check")
        return AiResult(
            questionType = j.optString("question_type", "unknown"),
            instructions = list("instructions"),
            answerChoices = list("answer_choices"),
            attentionCheck = attention?.optBoolean("detected") ?: false,
            explanation = attention?.optString("explanation").orEmpty()
                .ifBlank { j.optString("explanation") },
            suggestedAnswer = j.optString("suggested_answer"),
            confidence = j.optDouble("confidence", 0.0).coerceIn(0.0, 1.0),
            needsUserInput = j.optBoolean("needs_user_input"),
            pauseRequired = j.optBoolean("pause_required"),
            pauseReason = j.optString("pause_reason")
        )
    }

    private suspend fun request(path: String, body: String?): JSONObject = withContext(Dispatchers.IO) {
        if (!baseUrl.startsWith("https://")) throw BackendException("https required")
        var attempt = 0
        while (true) {
            attempt++
            var c: HttpURLConnection? = null
            try {
                c = URL(baseUrl + path).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000
                c.readTimeout = 45_000
                c.instanceFollowRedirects = false
                c.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = c.responseCode
                if (code == 200) {
                    return@withContext JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                }
                if (code < 500 || attempt >= 2) throw BackendException("HTTP $code")
            } catch (e: IOException) {
                if (attempt >= 2) throw e
            } finally {
                c?.disconnect()
            }
            delay(1500)
        }
        @Suppress("UNREACHABLE_CODE")
        throw IOException()
    }
}
