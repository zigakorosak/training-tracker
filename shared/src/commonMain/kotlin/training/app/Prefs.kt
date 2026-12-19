package training.app

/**
 * Persistent key-value storage: SharedPreferences on Android, NSUserDefaults on iPhone.
 * Values written are kept across restarts.
 */
interface KeyValueStore {
    fun getString(key: String, default: String?): String?
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun putString(key: String, value: String?)
    fun putBoolean(key: String, value: Boolean)
    fun putInt(key: String, value: Int)
    fun putLong(key: String, value: Long)
    fun remove(vararg keys: String)
}

/** Small key-value settings: the chosen folder and the in-progress session draft. */
class Prefs(private val sp: KeyValueStore) {

    var folder: String?
        get() = sp.getString("folder", null)
        set(v) = sp.putString("folder", v)

    /** File of the program last opened (as Program.file). */
    var program: String?
        get() = sp.getString("program", null)
        set(v) = sp.putString("program", v)

    /** Session view: true for the one-exercise focus page, false for the full list. */
    var focus: Boolean
        get() = sp.getBoolean("focus", true)
        set(v) = sp.putBoolean("focus", v)

    /** Floating rest timer over other apps while the app is in the background (needs the overlay permission). */
    /** Done on a timed set (`2x15s`) first counts the set down, then the rest. */
    var timedSets: Boolean
        get() = sp.getBoolean("timedSets", true)
        set(v) = sp.putBoolean("timedSets", v)

    var bubble: Boolean
        get() = sp.getBoolean("bubble", false)
        set(v) = sp.putBoolean("bubble", v)

    /** Where backups go; null: the phone's Download folder. */
    var backupFolder: String?
        get() = sp.getString("backup_folder", null)
        set(v) = sp.putString("backup_folder", v)

    /** When the last backup was made (epoch ms), 0 for never. */
    var lastBackup: Long
        get() = sp.getLong("last_backup", 0)
        set(v) = sp.putLong("last_backup", v)

    /** Volume page: bars per [volPeriod] (day, week, month) over the last [volLength] [volUnit]s; the number shown is [volNumber]. */
    var volPeriod: String
        get() = sp.getString("vol_period", "week")!!
        set(v) = sp.putString("vol_period", v)
    var volLength: Int
        get() = sp.getInt("vol_length", 8)
        set(v) = sp.putInt("vol_length", v)
    var volUnit: String
        get() = sp.getString("vol_unit", "week")!!
        set(v) = sp.putString("vol_unit", v)
    var volNumber: String
        get() = sp.getString("vol_number", "latest")!!
        set(v) = sp.putString("vol_number", v)
    /** Volume page: all sets, the `nocount` ones in their own colour, instead of hard sets only. */
    var volAll: Boolean
        get() = sp.getBoolean("vol_all", false)
        set(v) = sp.putBoolean("vol_all", v)

    /** Body page: the measurement shown (a body log column) and how many months back, 0 for all. */
    var bodyMetric: String
        get() = sp.getString("body_metric", "bw")!!
        set(v) = sp.putString("body_metric", v)
    var bodyMonths: Int
        get() = sp.getInt("body_months", 3)
        set(v) = sp.putInt("body_months", v)

    /** Widget [id]: background shown, and its opacity in percent. */
    fun widgetBackground(id: Int) = sp.getBoolean("widget_${id}_bg", true)
    fun widgetOpacity(id: Int) = sp.getInt("widget_${id}_alpha", 100)
    fun setWidget(id: Int, background: Boolean, opacity: Int) =
        run { sp.putBoolean("widget_${id}_bg", background); sp.putInt("widget_${id}_alpha", opacity) }
    /** Body measurements a Bodyweight or Overview widget draws, up to three; bodyweight by default. */
    fun widgetBody(id: Int): List<String> =
        sp.getString("widget_${id}_body", null)?.split(',')?.filter { it.isNotBlank() }?.ifEmpty { null } ?: listOf("bw")
    fun setWidgetBody(id: Int, names: List<String>) = sp.putString("widget_${id}_body", names.joinToString(","))
    fun forgetWidget(id: Int) = sp.remove("widget_${id}_bg", "widget_${id}_alpha", "widget_${id}_body")

    /** The session being logged, as log text, so a killed app can pick it up again. */
    var draft: String?
        get() = sp.getString("draft", null)
        set(v) = sp.putString("draft", v)

    /** When the workout in progress started (wall clock ms): its first set done or first timer started. */
    var workoutStart: Long?
        get() = sp.getLong("workout_start", 0).takeIf { it > 0 }
        set(v) = sp.putLong("workout_start", v ?: 0)

    /** When the last set of the workout in progress was marked done (wall clock ms): the workout's end. */
    var lastSetAt: Long?
        get() = sp.getLong("last_set_at", 0).takeIf { it > 0 }
        set(v) = sp.putLong("last_set_at", v ?: 0)

    /** A running stopwatch on an open-ended timed set (`1x?min`): "line,set,startMs". */
    var stopwatch: String?
        get() = sp.getString("stopwatch", null)
        set(v) = sp.putString("stopwatch", v)
}
