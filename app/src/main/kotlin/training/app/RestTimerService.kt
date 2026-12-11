package training.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Rest timer that keeps running when the app is in the background or the screen is off:
 * a foreground service with a countdown notification, and a vibration when rest is over.
 */
class RestTimerService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val finish = Runnable { done() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stop(); return START_NOT_STICKY }
            else -> {
                val seconds = intent?.getLongExtra(EXTRA_SECONDS, 0) ?: 0
                val label = intent?.getStringExtra(EXTRA_LABEL) ?: "Rest"
                if (seconds <= 0) { stop(); return START_NOT_STICKY }
                val endsAtWall = System.currentTimeMillis() + seconds * 1000
                _state.value = Timer(SystemClock.elapsedRealtime() + seconds * 1000, seconds, label)
                startForeground(ID, notification(label, endsAtWall), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                handler.removeCallbacks(finish)
                handler.postDelayed(finish, seconds * 1000)
            }
        }
        return START_NOT_STICKY
    }

    private fun done() {
        _state.value = null
        val vm = getSystemService(VibratorManager::class.java)
        vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 600), -1))
        val nm = getSystemService(NotificationManager::class.java)
        stopForeground(STOP_FOREGROUND_REMOVE)
        nm.notify(ID_DONE, baseBuilder(CHANNEL_DONE).setContentTitle("Rest over").setContentText("Next set").setAutoCancel(true).build())
        stopSelf()
    }

    private fun stop() {
        handler.removeCallbacks(finish)
        _state.value = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(finish)
        super.onDestroy()
    }

    private fun baseBuilder(channel: String = CHANNEL): Notification.Builder {
        ensureChannel(this)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_timer).setContentIntent(open)
    }

    private fun notification(label: String, endsAtWall: Long): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, RestTimerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return baseBuilder()
            .setContentTitle(label)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(endsAtWall)
            .setShowWhen(true)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .addAction(Notification.Action.Builder(null, "Stop", stopIntent).build())
            .build()
    }

    /** A running timer: ends at [endsAt] (elapsedRealtime ms). */
    data class Timer(val endsAt: Long, val totalSeconds: Long, val label: String)

    companion object {
        // the countdown is quiet (the app shows it); only "rest over" alerts
        private const val CHANNEL = "timer"
        private const val CHANNEL_DONE = "rest_over"
        private const val ID = 1
        private const val ID_DONE = 2
        private const val EXTRA_SECONDS = "seconds"
        private const val EXTRA_LABEL = "label"
        private const val ACTION_STOP = "stop"

        private val _state = MutableStateFlow<Timer?>(null)
        val state: StateFlow<Timer?> = _state

        fun start(context: Context, seconds: Long, label: String) {
            context.startForegroundService(
                Intent(context, RestTimerService::class.java).putExtra(EXTRA_SECONDS, seconds).putExtra(EXTRA_LABEL, label),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RestTimerService::class.java).setAction(ACTION_STOP))
        }

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.deleteNotificationChannel("rest") // 0.1/0.2: one loud channel for both
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Rest countdown", NotificationManager.IMPORTANCE_LOW))
            }
            if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Rest over", NotificationManager.IMPORTANCE_HIGH))
            }
        }
    }
}
