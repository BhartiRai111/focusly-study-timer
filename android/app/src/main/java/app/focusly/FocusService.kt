package app.focusly

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.media.RingtoneManager
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.min

/**
 * Runs the focus / break timer as a foreground service so it survives the app being closed.
 * While a focus phase runs, [Prefs.focusEndAt] is set; [BlockerAccessibilityService] reads it to know when to block.
 */
class FocusService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private lateinit var prefs: Prefs
    private var focusStartedAt = 0L
    private var focusTotalSec = 0
    private var subject = ""
    private val noise = NoisePlayer()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        val channel = NotificationChannel(CHANNEL, "Focus timer", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start(intent)
            ACTION_STOP -> stopTimer()
            else -> if (job == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(intent: Intent) {
        job?.cancel()
        subject = intent.getStringExtra(EXTRA_SUBJECT) ?: "Other"
        focusTotalSec = intent.getIntExtra(EXTRA_FOCUS_MIN, 25) * 60
        val breakSec = intent.getIntExtra(EXTRA_BREAK_MIN, 5) * 60
        val pomodoro = intent.getBooleanExtra(EXTRA_POMODORO, true)

        val first = notification("Focus", formatClock(focusTotalSec))
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, first)
        }

        job = scope.launch {
            focusStartedAt = System.currentTimeMillis()
            val focusEnd = focusStartedAt + focusTotalSec * 1000L
            prefs.focusEndAt = focusEnd
            if (prefs.focusSound) noise.start()
            runPhase(Phase.FOCUS, focusEnd, focusTotalSec)
            noise.stop()
            alert()

            prefs.focusEndAt = 0L
            prefs.addSession(StudySession(subject = subject, startedAt = focusStartedAt, seconds = focusTotalSec, completed = true))
            FocusState.sessionSaved()

            if (pomodoro) {
                runPhase(Phase.BREAK, System.currentTimeMillis() + breakSec * 1000L, breakSec)
                alert()
            }
            finish()
        }
    }

    private suspend fun runPhase(phase: Phase, endAt: Long, totalSec: Int) {
        var announced = false
        while (true) {
            val left = ceil((endAt - System.currentTimeMillis()) / 1000.0).toInt().coerceAtLeast(0)
            if (!announced) {
                RoomClient.sendState(phase.name.lowercase(), left, subject)
                announced = true
            }
            FocusState.update { it.copy(phase = phase, remainingSec = left, totalSec = totalSec, subject = subject) }
            val title = if (phase == Phase.FOCUS) "Focus · $subject" else "Break"
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(title, formatClock(left)))
            if (left <= 0) return
            delay(500)
        }
    }

    /** User pressed stop: keep partial progress of a focus phase if it was at least 5 seconds. */
    private fun stopTimer() {
        val wasFocus = FocusState.ui.value.phase == Phase.FOCUS
        job?.cancel()
        job = null
        noise.stop()
        if (wasFocus) {
            val elapsed = min(((System.currentTimeMillis() - focusStartedAt) / 1000).toInt(), focusTotalSec)
            if (elapsed >= 5) {
                prefs.addSession(StudySession(subject = subject, startedAt = focusStartedAt, seconds = elapsed, completed = false))
                FocusState.sessionSaved()
            }
        }
        finish()
    }

    /** Short vibration and the default notification sound when a phase ends. */
    private fun alert() {
        if (!prefs.alerts) return
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        }
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1))
        runCatching { RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() }
    }

    private fun finish() {
        prefs.focusEndAt = 0L
        RoomClient.sendState("idle", 0, "")
        FocusState.update { it.copy(phase = Phase.IDLE, remainingSec = 0, totalSec = 0) }
        job = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop).build())
            .build()
    }

    override fun onDestroy() {
        noise.stop()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "focus_timer"
        private const val NOTIF_ID = 1
        const val ACTION_START = "app.focusly.START"
        const val ACTION_STOP = "app.focusly.STOP"
        private const val EXTRA_SUBJECT = "subject"
        private const val EXTRA_FOCUS_MIN = "focusMin"
        private const val EXTRA_BREAK_MIN = "breakMin"
        private const val EXTRA_POMODORO = "pomodoro"

        fun startIntent(ctx: Context, subject: String, focusMin: Int, breakMin: Int, pomodoro: Boolean) =
            Intent(ctx, FocusService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_SUBJECT, subject)
                .putExtra(EXTRA_FOCUS_MIN, focusMin)
                .putExtra(EXTRA_BREAK_MIN, breakMin)
                .putExtra(EXTRA_POMODORO, pomodoro)

        fun stopIntent(ctx: Context) = Intent(ctx, FocusService::class.java).setAction(ACTION_STOP)
    }
}
