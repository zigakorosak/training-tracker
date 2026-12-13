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
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Rest timer that keeps running when the app is in the background or the screen is off:
 * a foreground service with a countdown notification, and a vibration when rest is over.
 * With the floating timer turned on (and the overlay permission granted), a small round countdown
 * floats over other apps while Training is in the background; drag it anywhere, tap it to come back.
 */
class RestTimerService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val finish = Runnable { done() }
    private val tick = object : Runnable {
        override fun run() {
            updateBubble()
            if (_state.value != null) handler.postDelayed(this, 500)
        }
    }
    private var bubble: TextView? = null
    private var bubbleX = 0
    private var bubbleY = 300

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

    private fun done() {
        _state.value = null
        hideBubble()
        val vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 600), -1))
        val nm = getSystemService(NotificationManager::class.java)
        stopForeground(STOP_FOREGROUND_REMOVE)
        nm.notify(ID_DONE, baseBuilder(CHANNEL_DONE).setContentTitle("Rest over").setContentText("Next set").setAutoCancel(true).build())
        stopSelf()
    }

    private fun stop() {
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

    private fun updateBubble() {
        val t = _state.value
        val show = t != null && !appVisible && Prefs(this).bubble && Settings.canDrawOverlays(this)
        if (!show) { hideBubble(); return }
        val view = bubble ?: createBubble() ?: return
        val left = ((t!!.endsAt - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
        view.text = "%d:%02d".format(left / 60, left % 60)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBubble(): TextView? {
        val wm = getSystemService(WindowManager::class.java) ?: return null
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 64f, resources.displayMetrics).toInt()
        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = bubbleX; y = bubbleY }
        val view = TextView(this).apply {
            setBackgroundResource(R.drawable.bubble_bg)
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            contentDescription = "Rest timer, tap to open Training"
        }
        // drag to move; a touch that hardly moves is a tap, which opens the app
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - downX).toInt()
                    params.y = startY + (e.rawY - downY).toInt()
                    bubbleX = params.x; bubbleY = params.y
                    runCatching { wm.updateViewLayout(v, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(e.rawX - downX) < 12 && abs(e.rawY - downY) < 12) {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    }
                    true
                }
                else -> false
            }
        }
        return runCatching { wm.addView(view, params); view }.getOrNull()?.also { bubble = it }
    }

    private fun hideBubble() {
        val view = bubble ?: return
        bubble = null
        runCatching { getSystemService(WindowManager::class.java)?.removeView(view) }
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

        /** True while the app's screen is showing (MainActivity started); the floating timer hides then. */
        @Volatile var appVisible = false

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
