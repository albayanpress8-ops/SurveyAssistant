package com.surveyassistant.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.core.content.ContextCompat
import com.surveyassistant.data.Session
import com.surveyassistant.overlay.OverlayService

/** Shows Android's own screen capture consent dialog. */
class ConsentActivity : ComponentActivity() {
    private val request = registerForActivityResult(StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ContextCompat.startForegroundService(
                this,
                Intent(this, OverlayService::class.java)
                    .setAction(OverlayService.ACTION_GRANT)
                    .putExtra(OverlayService.EXTRA_CODE, result.resultCode)
                    .putExtra(OverlayService.EXTRA_DATA, data)
            )
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Session.pickerOpen.value = true
        if (savedInstanceState != null) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        request.launch(
            if (Build.VERSION.SDK_INT >= 34) {
                manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else {
                manager.createScreenCaptureIntent()
            }
        )
    }

    override fun onDestroy() {
        if (isFinishing) Session.pickerOpen.value = false
        super.onDestroy()
    }

    companion object {
        fun open(context: Context) = context.startActivity(
            Intent(context, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
