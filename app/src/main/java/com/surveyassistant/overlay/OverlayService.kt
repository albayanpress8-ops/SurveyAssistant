package com.surveyassistant.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.surveyassistant.R
import com.surveyassistant.data.Session
import com.surveyassistant.ui.AppTheme
import com.surveyassistant.ui.AssistantContent
import com.surveyassistant.ui.MainActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class OverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val scope = MainScope()
    private var view: ComposeView? = null
    private lateinit var windows: WindowManager
    private lateinit var params: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        savedState.performAttach()
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (view == null) showOverlay()
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("overlay", getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, "overlay")
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.capture_status))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, notification, type)
    }

    private fun showOverlay() {
        windows = getSystemService(WindowManager::class.java)
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 24
            y = 240
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        val compose = ComposeView(this)
        compose.setViewTreeLifecycleOwner(this)
        compose.setViewTreeSavedStateRegistryOwner(this)
        compose.setContent { AppTheme { Overlay() } }
        windows.addView(compose, params)
        view = compose
        registry.currentState = Lifecycle.State.RESUMED
        Session.overlayRunning.value = true
        scope.launch {
            Session.pickerOpen.collect { compose.visibility = if (it) View.GONE else View.VISIBLE }
        }
    }

    private fun move(dx: Float, dy: Float) {
        val v = view ?: return
        val screen = resources.displayMetrics
        params.x = (params.x + dx.toInt()).coerceIn(0, maxOf(0, screen.widthPixels - v.width))
        params.y = (params.y + dy.toInt()).coerceIn(0, maxOf(0, screen.heightPixels - v.height))
        windows.updateViewLayout(v, params)
    }

    /** The panel needs focus for typing; the bubble must not steal it from the browser. */
    private fun setPanelFocus(open: Boolean) {
        val v = view ?: return
        params.flags = if (open) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (open) params.x = 0
        windows.updateViewLayout(v, params)
    }

    @Composable
    private fun Overlay() {
        var open by remember { mutableStateOf(false) }
        var large by remember { mutableStateOf(false) }
        val drag = Modifier.pointerInput(Unit) {
            detectDragGestures { change, amount ->
                change.consume()
                move(amount.x, amount.y)
            }
        }
        if (!open) {
            Image(
                painterResource(R.drawable.ic_logo),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.size(60.dp).then(drag).pointerInput(Unit) {
                    detectTapGestures { open = true; setPanelFocus(true) }
                }
            )
            return
        }
        val screen = LocalConfiguration.current
        Surface(
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.width(if (large) screen.screenWidthDp.dp else 320.dp)
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth().then(drag), verticalAlignment = Alignment.CenterVertically) {
                    Text("Survey Assistant", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { large = !large }) { Text(stringResource(R.string.expand)) }
                    TextButton(onClick = { open = false; setPanelFocus(false) }) {
                        Text(stringResource(R.string.minimize))
                    }
                    TextButton(onClick = { stopSelf() }) { Text(stringResource(R.string.close)) }
                }
                val max = (screen.screenHeightDp * if (large) 0.7f else 0.45f).dp
                Column(Modifier.heightIn(max = max).verticalScroll(rememberScrollState())) {
                    AssistantContent(onPick = { PickActivity.open(this@OverlayService) })
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        view?.let { windows.removeView(it) }
        view = null
        registry.currentState = Lifecycle.State.DESTROYED
        Session.overlayRunning.value = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.surveyassistant.STOP"
    }
}
