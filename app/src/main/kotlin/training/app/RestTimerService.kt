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
import android.os.Vibrator
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Rest timer that keeps running when the app is in the background or the screen is off:
 * a foreground service with a countdown notification, and a vibration when rest is over.
 * With the floating timer turned on (and the overlay permission granted), a round countdown ([Bubble])
 * floats over other apps while Training is in the background.
 */
class RestTimerService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val finish = Runnable { done() }
    private val tick = object : Runnable {
        override fun run() {
            updateBubble()
            if (_state.value != null) handler.postDelayed(this, if (bubble != null) 100 else 500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stop(); return START_NOT_STICKY }
            else -> {
                val seconds = intent?.getLongExtra(EXTRA_SECONDS, 0) ?: 0
                val label = intent?.getStringExtra(EXTRA_LABEL) ?: "Rest"
                if (seconds <= 0) { stop(); return START_NOT_STICKY }
                val thenSeconds = intent?.getLongExtra(EXTRA_THEN_SECONDS, 0) ?: 0
                then = if (thenSeconds > 0) thenSeconds to (intent?.getStringExtra(EXTRA_THEN_LABEL) ?: "Rest") else null
                working = intent?.getBooleanExtra(EXTRA_WORK, false) ?: false
                val endsAtWall = System.currentTimeMillis() + seconds * 1000
                _state.value = Timer(SystemClock.elapsedRealtime() + seconds * 1000, seconds, label)
                bubbleDismissed = false
                // the special-use type exists from Android 14; earlier versions take no type
                if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification(label, endsAtWall), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                else startForeground(ID, notification(label, endsAtWall))
                handler.removeCallbacks(finish)
                handler.postDelayed(finish, seconds * 1000)
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
        }
        return START_NOT_STICKY
    }

    /** After a timed set: the rest that follows it. */
    private var then: Pair<Long, String>? = null
    /** The running countdown is a timed set, not a rest. */
    private var working = false

    private fun done() {
        val next = then
        if (working) {
            vibrate(longArrayOf(0, 250, 150, 250))
            then = null; working = false
            if (next != null) { start(this, next.first, next.second); return }
            _state.value = null
            hideBubble()
            stopForeground(STOP_FOREGROUND_REMOVE)
            getSystemService(NotificationManager::class.java)
                .notify(ID_DONE, baseBuilder(CHANNEL_DONE).setContentTitle("Set over").setAutoCancel(true).build())
            stopSelf()
            return
        }
        _state.value = null
        hideBubble()
        vibrate(longArrayOf(0, 400, 200, 400, 200, 600))
        val nm = getSystemService(NotificationManager::class.java)
        stopForeground(STOP_FOREGROUND_REMOVE)
        nm.notify(ID_DONE, baseBuilder(CHANNEL_DONE).setContentTitle("Rest over").setContentText("Next set").setAutoCancel(true).build())
        stopSelf()
    }

    private fun vibrate(pattern: LongArray) {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    private fun stop() {
        then = null; working = false
        handler.removeCallbacks(finish)
        _state.value = null
        hideBubble()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(finish)
        handler.removeCallbacks(tick)
        hideBubble()
        super.onDestroy()
    }

    // ---- floating timer ---------------------------------------------------------------------------

    private var bubble: Bubble? = null
    /** Dropped on the X: stays hidden until the next rest starts. */
    private var bubbleDismissed = false

    private fun updateBubble() {
        val t = _state.value
        val show = t != null && !appVisible && !bubbleDismissed && Prefs(this).bubble && Settings.canDrawOverlays(this)
        if (!show) { hideBubble(); return }
        val b = bubble ?: Bubble(this) { bubbleDismissed = true; bubble = null }.also { bubble = it }
        if (!b.show()) { bubble = null; return }
        val leftMs = (t!!.endsAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        val left = (leftMs + 999) / 1000
        b.update("%d:%02d".format(left / 60, left % 60), leftMs / (t.totalSeconds * 1000f))
    }

    private fun hideBubble() {
        bubble?.hide()
        bubble = null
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
        private const val EXTRA_THEN_SECONDS = "thenSeconds"
        private const val EXTRA_THEN_LABEL = "thenLabel"
        private const val EXTRA_WORK = "work"
        private const val ACTION_STOP = "stop"

        /** True while the app's screen is showing (MainActivity started); the floating timer hides then. */
        @Volatile var appVisible = false

        private val _state = MutableStateFlow<Timer?>(null)
        val state: StateFlow<Timer?> = _state

        fun start(context: Context, seconds: Long, label: String) {
            context.startForegroundService(
                Intent(context, RestTimerService::class.java).putExtra(EXTRA_SECONDS, seconds).putExtra(EXTRA_LABEL, label),
            )
        }

        /** A timed set of [seconds], then [rest] (seconds, label) if any. */
        fun start(context: Context, seconds: Long, label: String, rest: Pair<Long, String>?) {
            val i = Intent(context, RestTimerService::class.java).putExtra(EXTRA_SECONDS, seconds).putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_WORK, true)
            rest?.let { i.putExtra(EXTRA_THEN_SECONDS, it.first).putExtra(EXTRA_THEN_LABEL, it.second) }
            context.startForegroundService(i)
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
