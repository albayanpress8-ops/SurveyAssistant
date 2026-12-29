package com.surveyassistant.ocr

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.surveyassistant.R
import com.surveyassistant.data.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** On-device recognition of a screenshot the person picked. The image is not copied or stored. */
object Ocr {
    suspend fun read(context: Context, uri: Uri) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = recognizer.process(InputImage.fromFilePath(context, uri)).await()
            val lines = result.textBlocks.flatMap { it.lines }
                .sortedBy { it.boundingBox?.top ?: 0 }
            if (lines.isEmpty()) {
                Session.fail(context.getString(R.string.err_ocr))
                return
            }
            val confidence = lines.map { it.confidence }.average().toFloat()
            Session.onScreenText(context, lines.joinToString("\n") { it.text }, confidence)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Session.fail(context.getString(R.string.err_ocr))
        } finally {
            recognizer.close()
        }
    }
}
