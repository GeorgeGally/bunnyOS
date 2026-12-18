package com.bunnyos.alarms

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.layout.Box
import com.bunnyos.MainActivity
import kotlinx.coroutines.delay

/**
 * Where the alarms layer of the clock section tells the crown and swipes whether it wants them.
 * The list scrolls itself while it has somewhere to go; at its ends, or once nothing scrolls,
 * the step moves on to the next face. Halfway through making an alarm every step belongs to that alarm.
 */
internal object AlarmNav {
    var onList = true
    var scrollStep: ((Int) -> Boolean)? = null

    /** Bumped when something outside the screen (the Friend's voice) saved an alarm, so the list reads the store again. */
    var external by androidx.compose.runtime.mutableIntStateOf(0)

    /** Where the Friend's voice wants the page to open instead of on New alarm: the alarm just set, or the list. Cleared on leaving. */
    var arrival by androidx.compose.runtime.mutableStateOf<AlarmWizard?>(null)

    /** True when the alarms took this step (+1 down, -1 up) and the clock stack should stay put. */
    fun take(dir: Int): Boolean = if (!onList) true else scrollStep?.invoke(dir) ?: false
}

/** The alarms, as a layer of the clock section's vertical stack. */
@Composable
internal fun AlarmsLayer(active: Boolean, onClose: () -> Unit, onLeave: (Int) -> Unit) = AlarmApp(active, onClose, onLeave)

/** [onLeave] moves on to the next face of the stack (+1 down, -1 up) when the list is dragged past its end. */
@Composable
private fun AlarmApp(active: Boolean, onClose: () -> Unit, onLeave: (Int) -> Unit = {}) {
    val activity = LocalActivity.current as ComponentActivity
    var canNotify by remember { mutableStateOf(false) }
    var accessRevision by remember { mutableIntStateOf(0) }
    val currentActive by rememberUpdatedState(active)
    val prefs = remember(activity) { activity.getSharedPreferences("bunnyos-alarm-access", android.content.Context.MODE_PRIVATE) }

    fun refresh() {
        val manager = activity.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(AlarmPlaybackService.CHANNEL)
        canNotify = manager.areNotificationsEnabled() && (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
        accessRevision++
        AlarmStore(activity).restore()
    }
    fun openAccess(action: String, notifications: Boolean = false) {
        val intent = Intent(action)
        if (notifications) intent.putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
        else intent.data = Uri.parse("package:${activity.packageName}")
        activity.startActivity(intent)
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    LaunchedEffect(active) { if (active) refresh() else AlarmPreview.stop() }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && currentActive) refresh()
            if (event == Lifecycle.Event.ON_STOP) AlarmPreview.stop()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer); AlarmPreview.stop() }
    }
    CompositionLocalProvider(LocalAlarmActive provides active, LocalAlarmLeave provides onLeave) {
        val ringing = AlarmPlaybackService.ringing
        if (ringing != null) AlarmRingingScreen(ringing,
            { answerAlarm(activity, ringing, true) }, { answerAlarm(activity, ringing, false) })
        else {
        // the intro greets every arrival, then makes way for New alarm by itself (a tap hurries it); leaving the page brings it back
        var started by remember { mutableStateOf(false) }
        LaunchedEffect(active) {
            if (active && !started) { delay(SPLASH_MS); started = true }
        }
        // only a page that was open can be left: it is already drawn, not yet active, while it slides in
        DisposableEffect(active) { onDispose { if (active) { started = false; AlarmNav.arrival = null } } }
        Box {
        AlarmScreen(canNotify, accessRevision, arrival = AlarmNav.arrival,
            onRequestNotifications = {
                if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    if (prefs.getBoolean("asked", false) && !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                        openAccess(Settings.ACTION_APP_NOTIFICATION_SETTINGS, true)
                    } else {
                        prefs.edit().putBoolean("asked", true).apply()
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                } else openAccess(Settings.ACTION_APP_NOTIFICATION_SETTINGS, true)
            },
            onRequestExact = { openAccess(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) },
            onClose = onClose)
        if (!started && AlarmNav.arrival == null) PageSplash("Alarms", onSkip = { started = true }) { AlarmClockHero(it, ringing = true) }
        }
        }
    }
}

class AlarmsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        setContent {
            AlarmApp(true, onClose = {
                startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_CLOCK))
                finish()
            })
        }
    }
}

internal fun answerAlarm(context: android.content.Context, alarm: Alarm, snooze: Boolean) {
    context.startService(Intent(context, AlarmPlaybackService::class.java)
        .setAction(if (snooze) AlarmPlaybackService.SNOOZE else AlarmPlaybackService.DISMISS)
        .putExtra("id", alarm.id))
}

class AlarmRingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        setContent {
            val quiet = AlarmPlaybackService.ringing == null && !TimerRingService.state.audible
            LaunchedEffect(quiet) { if (quiet) finish() }
            RingingLayer()
        }
    }
}

/** Whatever is ringing, over everything else; nothing when all is quiet. */
@Composable
internal fun RingingLayer() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val alarm = AlarmPlaybackService.ringing
    if (alarm != null) AlarmRingingScreen(alarm, { answerAlarm(context, alarm, true) }, { answerAlarm(context, alarm, false) })
    else if (TimerRingService.state.audible) TimerRingingScreen { TimerRingService.dismiss(context) }
}
