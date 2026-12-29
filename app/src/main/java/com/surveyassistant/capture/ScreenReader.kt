package com.surveyassistant.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Holds one user-approved projection. The display has no surface between taps,
 * so no frames are delivered to the app until grab() is called.
 */
class ScreenReader(
    private val context: Context,
    private val projection: MediaProjection,
    onStopped: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            display?.release()
            display = null
            onStopped()
        }
    }
    private var display: VirtualDisplay?

    init {
        projection.registerCallback(callback, handler)
        val (w, h, dpi) = size()
        display = projection.createVirtualDisplay(
            "survey-read", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, handler
        )
    }

    @Suppress("DEPRECATION")
    private fun size(): Triple<Int, Int, Int> {
        val windows = context.getSystemService(WindowManager::class.java)
        val dpi = context.resources.configuration.densityDpi
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = windows.maximumWindowMetrics.bounds
            Triple(b.width(), b.height(), dpi)
        } else {
            val m = DisplayMetrics()
            windows.defaultDisplay.getRealMetrics(m)
            Triple(m.widthPixels, m.heightPixels, dpi)
        }
    }

    suspend fun grab(): Bitmap? {
        val target = display ?: return null
        val (w, h, dpi) = size()
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        try {
            return withTimeoutOrNull(3000) {
                suspendCancellableCoroutine { continuation ->
                    reader.setOnImageAvailableListener({ r ->
                        val image = r.acquireLatestImage()
                        if (image != null) {
                            if (continuation.isActive) continuation.resume(toBitmap(image))
                            image.close()
                        }
                    }, handler)
                    target.resize(w, h, dpi)
                    target.surface = reader.surface
                }
            }
        } finally {
            display?.surface = null
            reader.setOnImageAvailableListener(null, null)
            reader.close()
        }
    }

    private fun toBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val padded = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        return Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
    }

    fun stop() {
        display?.release()
        display = null
        projection.unregisterCallback(callback)
        projection.stop()
    }
}
