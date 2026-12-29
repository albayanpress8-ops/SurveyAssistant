package com.surveyassistant.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.lifecycle.lifecycleScope
import com.surveyassistant.data.Session
import com.surveyassistant.ocr.Ocr
import kotlinx.coroutines.launch

/** Transparent screen that lets the floating panel open the system photo picker. */
class PickActivity : ComponentActivity() {
    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) {
            finish()
        } else {
            lifecycleScope.launch {
                Ocr.read(applicationContext, uri)
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Session.pickerOpen.value = true
        if (savedInstanceState == null) {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
    }

    override fun onDestroy() {
        if (isFinishing) Session.pickerOpen.value = false
        super.onDestroy()
    }

    companion object {
        fun open(context: Context) = context.startActivity(
            Intent(context, PickActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
