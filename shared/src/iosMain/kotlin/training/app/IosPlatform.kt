@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package training.app

import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import platform.Foundation.NSBundle
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDirectoryEnumerator
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLBookmarkResolutionWithoutUI
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.create
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.stringWithContentsOfURL
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import training.syntax.Day

/** NSUserDefaults as the shared [KeyValueStore]. */
class DefaultsStore : KeyValueStore {
    private val d = NSUserDefaults.standardUserDefaults
    override fun getString(key: String, default: String?) = d.stringForKey(key) ?: default
    override fun getBoolean(key: String, default: Boolean) = if (d.objectForKey(key) == null) default else d.boolForKey(key)
    override fun getInt(key: String, default: Int) = if (d.objectForKey(key) == null) default else d.integerForKey(key).toInt()
    override fun getLong(key: String, default: Long) = if (d.objectForKey(key) == null) default else d.integerForKey(key)
    override fun putString(key: String, value: String?) = if (value == null) d.removeObjectForKey(key) else d.setObject(value, key)
    override fun putBoolean(key: String, value: Boolean) = d.setBool(value, key)
    override fun putInt(key: String, value: Int) = d.setInteger(value.toLong(), key)
    override fun putLong(key: String, value: Long) = d.setInteger(value, key)
    override fun remove(vararg keys: String) = keys.forEach { d.removeObjectForKey(it) }
}

/**
 * A folder picked in the Files app, kept as a security-scoped bookmark (stored base64 in the settings,
 * so the folder setting is `bookmark:...`). Access starts when the bookmark is resolved and stays on.
 */
object Bookmarks {
    private const val PREFIX = "bookmark:"
    private val opened = mutableMapOf<String, NSURL>()

    /** The folder setting for [url], picked just now (access already granted by the picker). */
    fun save(url: NSURL): String? {
        val started = url.startAccessingSecurityScopedResource()
        val data = memScoped {
            val err = alloc<ObjCObjectVar<NSError?>>()
            url.bookmarkDataWithOptions(0u, null, null, err.ptr)
        }
        if (started) url.stopAccessingSecurityScopedResource()
        return data?.let { PREFIX + it.base64EncodedStringWithOptions(0u) }
    }

    fun resolve(folder: String): NSURL? {
        opened[folder]?.let { return it }
        if (!folder.startsWith(PREFIX)) return NSURL.fileURLWithPath(folder)
        val data = NSData.create(base64EncodedString = folder.removePrefix(PREFIX), options = 0u) ?: return null
        val url = memScoped {
            val err = alloc<ObjCObjectVar<NSError?>>()
            NSURL.URLByResolvingBookmarkData(data, NSURLBookmarkResolutionWithoutUI, null, null, err.ptr)
        } ?: return null
        url.startAccessingSecurityScopedResource()
        opened[folder] = url
        return url
    }
}

/** The data folder through NSFileManager, below a bookmarked [root]. */
class UrlFiles(private val root: NSURL?) : Files {
    private val fm = NSFileManager.defaultManager

    private fun url(path: String): NSURL? = root?.URLByAppendingPathComponent(path)

    override fun walk(dir: String): List<String> {
        val base = url(dir) ?: return emptyList()
        val basePath = base.path ?: return emptyList()
        if (!isDirectory(dir)) return emptyList()
        val e: NSDirectoryEnumerator = fm.enumeratorAtPath(basePath) ?: return emptyList()
        val out = mutableListOf<String>()
        while (true) {
            val rel = e.nextObject() as? String ?: break
            // never into an `ignore` folder
            if (rel.substringAfterLast('/').equals("ignore", ignoreCase = true) && isDirectory("$dir/$rel")) { e.skipDescendants(); continue }
            if (!isDirectory("$dir/$rel")) out += "$dir/$rel"
        }
        return out
    }

    override fun read(path: String): String? {
        val u = url(path) ?: return null
        return memScoped {
            val err = alloc<ObjCObjectVar<NSError?>>()
            NSString.stringWithContentsOfURL(u, NSUTF8StringEncoding, err.ptr)
        }
    }

    override fun write(path: String, text: String) {
        val u = url(path) ?: error("no folder")
        u.URLByDeletingLastPathComponent?.let { fm.createDirectoryAtURL(it, true, null, null) }
        val ok = memScoped {
            val err = alloc<ObjCObjectVar<NSError?>>()
            @Suppress("CAST_NEVER_SUCCEEDS")
            (text as NSString).writeToURL(u, true, NSUTF8StringEncoding, err.ptr)
        }
        check(ok) { "could not write $path" }
    }

    override fun isDirectory(dir: String): Boolean {
        val p = url(dir)?.path ?: return false
        return memScoped {
            val isDir = alloc<kotlinx.cinterop.BooleanVar>()
            fm.fileExistsAtPath(p, isDir.ptr) && isDir.value
        }
    }

    override val description: String get() = root?.lastPathComponent ?: "?"
}

/**
 * The rest timer on iPhone: counts down in the app, and a local notification says when the rest is
 * over while the app is in the background (iOS has no foreground service).
 */
class IosRestTimer(private val now: () -> Long) : RestTimer {
    private val _state = MutableStateFlow<Timer?>(null)
    override val state: StateFlow<Timer?> = _state
    private val scope: CoroutineScope = MainScope()
    private var job: Job? = null
    private val center = UNUserNotificationCenter.currentNotificationCenter()

    init {
        center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { _, _ -> }
    }

    override fun clock() = now()

    override fun start(seconds: Long, label: String) = start(seconds, label, null, work = false)

    override fun start(seconds: Long, label: String, rest: Pair<Long, String>?) = start(seconds, label, rest, work = true)

    private fun start(seconds: Long, label: String, rest: Pair<Long, String>?, work: Boolean) {
        job?.cancel()
        center.removeAllPendingNotificationRequests()
        val total = seconds + (rest?.first ?: 0)
        notify(total, if (rest != null || !work) "Rest over" else "Set over", if (rest != null) "Next set" else label)
        job = scope.launch {
            _state.value = Timer(now() + seconds * 1000, seconds, label)
            delay(seconds * 1000)
            if (rest != null) {
                _state.value = Timer(now() + rest.first * 1000, rest.first, rest.second)
                delay(rest.first * 1000)
            }
            _state.value = null
        }
    }

    private fun notify(afterSeconds: Long, title: String, body: String) {
        if (afterSeconds <= 0) return
        val content = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody(body)
            setSound(UNNotificationSound.defaultSound)
        }
        val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(afterSeconds.toDouble(), false)
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier("rest", content, trigger), null)
    }

    override fun stop() {
        job?.cancel()
        center.removeAllPendingNotificationRequests()
        _state.value = null
    }
}

/** iPhone's side of the shared app. */
class IosPlatform : Platform {
    override val store: KeyValueStore = DefaultsStore()

    override fun files(folder: String): Files = UrlFiles(Bookmarks.resolve(folder))

    override fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    override fun today(): Day {
        val c = NSCalendar.currentCalendar.components(NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay, NSDate())
        return Day(c.year.toInt(), c.month.toInt(), c.day.toInt())
    }

    override fun minuteOfDay(epochMillis: Long): Int {
        val date = NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0)
        val c = NSCalendar.currentCalendar.components(NSCalendarUnitHour or NSCalendarUnitMinute, date)
        return (c.hour * 60 + c.minute).toInt()
    }

    private val formatter = NSDateFormatter()

    override fun monthName(month: Int, short: Boolean): String =
        ((if (short) formatter.shortStandaloneMonthSymbols else formatter.standaloneMonthSymbols)?.getOrNull(month - 1) as? String) ?: month.toString()

    // weekdaySymbols start on Sunday; Day.dayOfWeek is 1 = Monday
    override fun weekdayName(dayOfWeek: Int): String =
        (formatter.weekdaySymbols?.getOrNull(dayOfWeek % 7) as? String) ?: ""

    override val timer: RestTimer = IosRestTimer(::nowMillis)

    // no notification that stays on iPhone without a Live Activity; the clock shows in the app
    override fun showWorkoutClock(start: Long) {}
    override fun cancelWorkoutClock() {}

    override fun keepScreenOn(on: Boolean) {
        UIApplication.sharedApplication.idleTimerDisabled = on
    }

    override fun share(subject: String, text: String) {
        val vc = UIActivityViewController(listOf(text), null)
        topController()?.presentViewController(vc, true, null)
    }

    override val versionName: String
        get() = NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String ?: "?"

    override val io = Dispatchers.IO
}
