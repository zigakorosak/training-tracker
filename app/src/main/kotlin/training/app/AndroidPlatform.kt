package training.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import training.syntax.Day
import java.io.File
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** The wallpaper colours on Android 12+. */
fun dynamicColors(context: Context, dark: Boolean): ColorScheme? = when {
    Build.VERSION.SDK_INT < 31 -> null
    dark -> dynamicDarkColorScheme(context)
    else -> dynamicLightColorScheme(context)
}

/** Android's side of the shared app: plain files, SharedPreferences, the timer service, widgets, the APK updater. */
class AndroidPlatform(private val app: Application) : Platform {
    override val store: KeyValueStore = SharedPrefsStore(app)

    override fun files(folder: String): Files = FileFiles(File(folder))

    override fun needsFilePermission() = !Environment.isExternalStorageManager()

    override fun nowMillis() = System.currentTimeMillis()

    override fun today(): Day = LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }

    override fun minuteOfDay(epochMillis: Long): Int =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }

    override fun monthName(month: Int, short: Boolean): String =
        Month.of(month).getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, Locale.getDefault())

    override fun weekdayName(dayOfWeek: Int): String = DayOfWeek.of(dayOfWeek).getDisplayName(TextStyle.FULL, Locale.getDefault())

    override val timer: RestTimer = object : RestTimer {
        override val state: StateFlow<Timer?> get() = RestTimerService.state
        override fun clock() = SystemClock.elapsedRealtime()
        override fun start(seconds: Long, label: String) = RestTimerService.start(app, seconds, label)
        override fun start(seconds: Long, label: String, rest: Pair<Long, String>?) = RestTimerService.start(app, seconds, label, rest)
        override fun stop() = RestTimerService.stop(app)
    }

    override fun showWorkoutClock(start: Long) = WorkoutClock.show(app, start)
    override fun cancelWorkoutClock() = WorkoutClock.cancel(app)

    override fun keepScreenOn(on: Boolean) {
        val w = MainActivityRef.get()?.window ?: return
        if (on) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun refreshWidgets() = BaseWidget.refreshAll(app)
    override val hasWidgets get() = true

    override fun share(subject: String, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, subject)
        app.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override val versionName: String get() = runCatching { ApkUpdater.installedVersion(app) }.getOrDefault("?")

    override val updater: Updater = object : Updater {
        override val state get() = ApkUpdater.state
        override suspend fun check(force: Boolean) = ApkUpdater.check(app, force)
        override suspend fun install(version: String, url: String) = ApkUpdater.install(app, version, url)
        override fun dismiss() = ApkUpdater.dismiss()
    }

    override val backups: Backups get() = ZipBackups

    override val overlay: Overlay = object : Overlay {
        override fun canDraw() = Settings.canDrawOverlays(app)
        override fun requestPermission() {
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    override val io = Dispatchers.IO
}

/** The activity on screen, for window flags (keep the screen on). */
object MainActivityRef {
    private var ref = WeakReference<MainActivity>(null)
    fun set(a: MainActivity?) { ref = WeakReference(a) }
    fun get(): MainActivity? = ref.get()
}
