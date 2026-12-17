package training.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.RemoteViews
import training.syntax.BodySeries
import training.syntax.Day
import training.syntax.bodyLabel
import training.syntax.bodySeries
import training.syntax.Resolver
import training.syntax.Workspace
import training.syntax.fmtNum
import training.syntax.parseLog
import training.syntax.programOf
import training.syntax.trained
import training.syntax.weeklyVolume
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread

// Home-screen widgets: Next session, Volume, Bodyweight, and an Overview of the three. Each reads the
// data folder like the app does, off the main thread, and is redrawn when the app saves something and
// every half hour. Each widget's background (on or off, opacity) is set in WidgetSettingsActivity.

/** What the widgets show, read once per update. */
internal class WidgetData(
    val program: String?,
    val session: String?,
    val programDetail: String,
    /** Working sets per week, oldest first, the last of them this week. */
    val weeks: List<Int>,
    /** This week's most trained muscles. */
    val muscles: List<Pair<String, Int>>,
    /** Every body measurement, bodyweight first: all its points up to today. */
    val body: List<BodySeries>,
) {
    companion object {
        private const val WEEKS = 8

        fun load(context: Context): WidgetData? {
            val prefs = Prefs(context)
            val dir = File(prefs.folder ?: return null)
            if (!File(dir, "programs").isDirectory && !File(dir, "logs").isDirectory) return null
            val ws = Workspace.load(DataFolder(dir).readAll())
            val today = LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }

            // as the app: the program picked on the home screen, else the one logged last
            val p = ws.programs.firstOrNull { it.file == prefs.program }
                ?: ws.sessions.lastOrNull { it.name != null && trained(it) }?.let { programOf(ws, it) }
                ?: ws.programs.firstOrNull()
            var session: String? = null
            var detail = ""
            if (p != null) runCatching {
                val n = Resolver(ws, p).next(today)
                val names = p.mesos.flatMap { m -> m.sessions.map { it.name.lowercase() } }.toSet()
                val draft = prefs.draft?.let { parseLog(it, "draft").value.firstOrNull() }?.takeIf { it.date == today && it.name?.lowercase() in names }
                session = draft?.name ?: n.position.session
                val last = ws.sessions.lastOrNull { it.name?.lowercase() in names && !it.settings.noCount && trained(it) }?.date
                detail = listOfNotNull(
                    if (draft != null) "In progress" else if (n.deload) "Deload" else null,
                    "meso ${n.position.meso}, week ${n.position.micro}",
                    last?.let { "last ${ago(it, today)}" },
                ).joinToString(" · ")
            }

            val vol = weeklyVolume(ws).associateBy { it.week }
            val monday = today.weekStart()
            val weeks = (WEEKS - 1 downTo 0).map { i -> vol[monday.plusDays(-7L * i)]?.let { it.sets.values.sum() + it.untagged.values.sum() } ?: 0 }
            val muscles = vol[monday]?.sets?.entries?.sortedByDescending { it.value }?.map { it.key to it.value } ?: emptyList()

            val body = bodySeries(ws).map { s -> s.copy(points = s.points.filter { it.first <= today }) }.filter { it.points.isNotEmpty() }
            return WidgetData(p?.name, session, detail, weeks, muscles, body)
        }

        fun ago(d: Day, today: Day): String = when (val n = today.epochDay - d.epochDay) {
            0L -> "today"
            1L -> "yesterday"
            else -> "$n days ago"
        }
    }
}

/** Shared by the four widgets: background, click targets, the parts each one has. */
abstract class BaseWidget : AppWidgetProvider() {
    internal abstract val layout: Int

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw(context, manager, ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        redraw(context, manager, intArrayOf(id))

    override fun onDeleted(context: Context, ids: IntArray) { ids.forEach { Prefs(context).forgetWidget(it) } }

    private fun redraw(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        thread {
            try {
                val data = runCatching { WidgetData.load(context) }.getOrNull()
                ids.forEach { id -> runCatching { manager.updateAppWidget(id, build(context, id, data, manager.getAppWidgetOptions(id))) } }
            } finally {
                pending.finish()
            }
        }
    }

    private fun build(context: Context, id: Int, data: WidgetData?, options: Bundle): RemoteViews {
        val v = RemoteViews(context.packageName, layout)
        val prefs = Prefs(context)
        if (prefs.widgetBackground(id)) {
            v.setViewVisibility(R.id.widget_bg, View.VISIBLE)
            v.setInt(R.id.widget_bg, "setImageAlpha", prefs.widgetOpacity(id) * 255 / 100)
        } else v.setViewVisibility(R.id.widget_bg, View.GONE)
        v.setOnClickPendingIntent(R.id.widget_root, open(context, "home"))
        val d = context.resources.displayMetrics.density
        // the widget's size in px, for charts drawn to fit
        val w = (options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) * d).toInt()
        val h = (options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110) * d).toInt()
        fill(context, v, data, w, h, prefs.widgetBody(id))
        return v
    }

    internal abstract fun fill(context: Context, v: RemoteViews, data: WidgetData?, w: Int, h: Int, body: List<String>)

    internal fun program(context: Context, v: RemoteViews, data: WidgetData?) {
        v.setTextViewText(R.id.program_title, data?.program ?: "Training")
        v.setTextViewText(R.id.program_session, data?.session ?: if (data == null) "Open the app" else "No program")
        v.setTextViewText(R.id.program_detail, data?.programDetail ?: "")
        v.setOnClickPendingIntent(R.id.part_program, open(context, TARGET_SESSION))
    }

    internal fun volume(context: Context, v: RemoteViews, data: WidgetData?, chartW: Int, chartH: Int, short: Boolean) {
        val week = data?.weeks?.lastOrNull() ?: 0
        v.setTextViewText(R.id.volume_title, if (short) "Sets" else "Working sets")
        v.setTextViewText(R.id.volume_value, "$week this week")
        val min = (24 * context.resources.displayMetrics.density).toInt()
        if (data != null) v.setImageViewBitmap(R.id.volume_chart, Charts.bars(data.weeks, chartW.coerceAtLeast(min), chartH.coerceAtLeast(min), context))
        if (!short) v.setTextViewText(
            R.id.volume_detail,
            data?.muscles?.take(3)?.joinToString(" · ") { (m, n) -> "${m.replaceFirstChar(Char::uppercase)} $n" }?.ifEmpty { null } ?: "Last 8 weeks",
        )
        v.setOnClickPendingIntent(R.id.part_volume, open(context, TARGET_VOLUME))
    }

    /**
     * The body part: one measurement (bodyweight by default) with its 90-day change and 7-day average, or up
     * to three on one chart, each line in its own colour and named in that colour's dot in the title.
     */
    internal fun body(context: Context, v: RemoteViews, data: WidgetData?, names: List<String>, chartW: Int, chartH: Int, short: Boolean) {
        val today = LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }
        val since = today.plusDays(-90)
        val picked = names.mapNotNull { n -> data?.body?.firstOrNull { it.name == n } }.take(3)
        val series = picked.map { it.points.filter { p -> p.first >= since } }
        fun value(s: BodySeries) = fmtNum(Math.round(s.points.last().second * 10) / 10.0) + if (s.unit.isEmpty()) "" else " ${s.unit}"
        if (picked.size <= 1) {
            val s = picked.firstOrNull()
            v.setTextViewText(R.id.bw_title, s?.label ?: names.firstOrNull()?.let { bodyLabel(it) } ?: "Bodyweight")
            v.setTextViewText(R.id.bw_value, s?.let { value(it) } ?: if (short) "Log it" else "Tap to log")
            if (!short) {
                val pts = series.firstOrNull() ?: emptyList()
                val change = if (pts.size >= 2) pts.last().second - pts.first().second else null
                val unit = s?.unit?.let { if (it.isEmpty()) "" else " $it" } ?: ""
                v.setTextViewText(
                    R.id.bw_detail,
                    listOfNotNull(
                        s?.let { WidgetData.ago(it.points.last().first, today) },
                        s?.let { avg7(it.points) }?.let { "7-day avg ${fmtNum(Math.round(it * 10) / 10.0)}" },
                        change?.let { (if (it > 0) "+" else if (it < 0) "−" else "±") + fmtNum(Math.round(kotlin.math.abs(it) * 10) / 10.0) + "$unit in 90 days" },
                    ).joinToString(" · "),
                )
            }
        } else {
            // names in white text, each after a dot in its line's colour
            val title = SpannableStringBuilder()
            picked.forEachIndexed { i, s ->
                if (i > 0) title.append("  ")
                val at = title.length
                title.append("● ")
                title.setSpan(ForegroundColorSpan(Charts.SERIES[i]), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                title.append(s.label)
            }
            v.setTextViewText(R.id.bw_title, title)
            v.setTextViewText(R.id.bw_value, picked.joinToString(" · ") { value(it) })
            if (!short) v.setTextViewText(R.id.bw_detail, "Last 90 days")
        }
        val min = (24 * context.resources.displayMetrics.density).toInt()
        if (data != null) v.setImageViewBitmap(
            R.id.bw_chart,
            if (series.size <= 1) Charts.line(series.firstOrNull() ?: emptyList(), chartW.coerceAtLeast(min), chartH.coerceAtLeast(min), context)
            else Charts.lines(series, chartW.coerceAtLeast(min), chartH.coerceAtLeast(min), context),
        )
        v.setOnClickPendingIntent(R.id.part_bw, open(context, TARGET_BODYWEIGHT))
    }

    companion object {
        private val all = listOf(TrainingWidget::class.java, VolumeWidget::class.java, BodyweightWidget::class.java, OverviewWidget::class.java)

        /** Opens the app at [target]; one request code per target, so the four stay apart. */
        internal fun open(context: Context, target: String): PendingIntent = PendingIntent.getActivity(
            context, target.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Redraws every widget, e.g. after a log or a bodyweight was saved. */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            for (c in all) {
                val ids = manager.getAppWidgetIds(ComponentName(context, c))
                if (ids.isEmpty()) continue
                context.sendBroadcast(Intent(context, c).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
            }
        }
    }
}

/** Next session of the program picked on the home screen. Tap: start or resume it. */
class TrainingWidget : BaseWidget() {
    override val layout = R.layout.widget
    override fun fill(context: Context, v: RemoteViews, data: WidgetData?, w: Int, h: Int, body: List<String>) = program(context, v, data)

    companion object {
        /** Redraws every Training widget. */
        fun refresh(context: Context) = refreshAll(context)
    }
}

/** Working sets per week for 8 weeks. Tap: the volume page. */
class VolumeWidget : BaseWidget() {
    override val layout = R.layout.widget_volume
    override fun fill(context: Context, v: RemoteViews, data: WidgetData?, w: Int, h: Int, body: List<String>) {
        val d = context.resources.displayMetrics.density
        volume(context, v, data, w - (32 * d).toInt(), h - (100 * d).toInt(), short = false)
    }
}

/** Latest bodyweight (or other measurements) and the last 90 days. Tap: log today's body measurements. */
class BodyweightWidget : BaseWidget() {
    override val layout = R.layout.widget_bodyweight
    override fun fill(context: Context, v: RemoteViews, data: WidgetData?, w: Int, h: Int, body: List<String>) {
        val d = context.resources.displayMetrics.density
        body(context, v, data, body, w - (32 * d).toInt(), h - (100 * d).toInt(), short = false)
    }
}

/** Next session on the left; volume and bodyweight stacked on the right. Each part opens its own screen. */
class OverviewWidget : BaseWidget() {
    override val layout = R.layout.widget_overview
    override fun fill(context: Context, v: RemoteViews, data: WidgetData?, w: Int, h: Int, body: List<String>) {
        val d = context.resources.displayMetrics.density
        val chartW = w / 2 - (32 * d).toInt()
        val chartH = h / 2 - (46 * d).toInt()
        program(context, v, data)
        volume(context, v, data, chartW, chartH, short = true)
        body(context, v, data, body, chartW, chartH, short = true)
    }
}

/** Small charts drawn into bitmaps (widgets cannot draw themselves). Numbers only, no labels on them. */
internal object Charts {
    private const val ACCENT = Bubble.ACCENT
    /** Line colours when a widget draws several measurements (validated on the black card, all pairs). */
    val SERIES = intArrayOf(0xFF338CED.toInt(), 0xFFE76624.toInt(), 0xFF00A888.toInt())

    /** One bar per value, the last one (now) full colour, the rest dimmer. */
    fun bars(values: List<Int>, w: Int, h: Int, context: Context): Bitmap {
        val d = context.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val top = values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val gap = 3 * d
        val bw = (w - gap * (values.size - 1)) / values.size
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = RectF()
        values.forEachIndexed { i, n ->
            val x = i * (bw + gap)
            // an empty week is left blank
            if (n > 0) {
                p.color = if (i == values.lastIndex) ACCENT else (ACCENT and 0x00FFFFFF) or (0x8C shl 24)
                r.set(x, h - (h * n / top.toFloat()).coerceAtLeast(2 * d), x + bw, h.toFloat())
                c.drawRoundRect(r, 3 * d, 3 * d, p)
            }
        }
        return bmp
    }

    /** A line through the points, dated on the x axis, with a dot on the last one. */
    fun line(points: List<Pair<Day, Double>>, w: Int, h: Int, context: Context): Bitmap {
        val d = context.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val pad = 5 * d
        if (points.isEmpty()) return bmp
        val lo = points.minOf { it.second }
        val hi = points.maxOf { it.second }
        val span = (hi - lo).takeIf { it >= 0.5 } ?: 1.0
        val t0 = points.first().first.epochDay
        val days = (points.last().first.epochDay - t0).coerceAtLeast(1)
        fun x(p: Pair<Day, Double>) = if (points.size == 1) w / 2f else pad + (w - 2 * pad) * (p.first.epochDay - t0) / days.toFloat()
        fun y(p: Pair<Day, Double>) = if (hi - lo < 0.5) h / 2f else pad + (h - 2 * pad) * (1 - ((p.second - lo) / span)).toFloat()
        val path = Path()
        points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p), y(p)) else path.lineTo(x(p), y(p)) }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT; style = Paint.Style.STROKE; strokeWidth = 2 * d; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND })
        val last = points.last()
        c.drawCircle(x(last), y(last), 4 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT })
        return bmp
    }

    /**
     * Several measurements over the same dates, each scaled to its own low-high (kg and cm share no axis;
     * the widget shows the values as text), a dot on each line's last point.
     */
    fun lines(series: List<List<Pair<Day, Double>>>, w: Int, h: Int, context: Context): Bitmap {
        val d = context.resources.displayMetrics.density
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val pad = 5 * d
        val all = series.flatten()
        if (all.isEmpty()) return bmp
        val t0 = all.minOf { it.first.epochDay }
        val days = (all.maxOf { it.first.epochDay } - t0).coerceAtLeast(1)
        fun x(p: Pair<Day, Double>) = pad + (w - 2 * pad) * (p.first.epochDay - t0) / days.toFloat()
        series.forEachIndexed { i, points ->
            if (points.isEmpty()) return@forEachIndexed
            val lo = points.minOf { it.second }
            val hi = points.maxOf { it.second }
            val flat = hi - lo < 1e-6
            fun y(p: Pair<Day, Double>) = if (flat) h / 2f else pad + (h - 2 * pad) * (1 - ((p.second - lo) / (hi - lo))).toFloat()
            val color = SERIES[i % SERIES.size]
            val path = Path()
            points.forEachIndexed { j, p -> if (j == 0) path.moveTo(x(p), y(p)) else path.lineTo(x(p), y(p)) }
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = 2 * d; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND })
            val last = points.last()
            c.drawCircle(x(last), y(last), 5.5f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF000000.toInt() })
            c.drawCircle(x(last), y(last), 3.5f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        }
        return bmp
    }
}

/** Mean of the entries in the 7 days up to and including the last one; null with none. */
internal fun avg7(points: List<Pair<Day, Double>>): Double? {
    val last = points.lastOrNull() ?: return null
    val week = points.filter { it.first.epochDay > last.first.epochDay - 7 }
    return week.sumOf { it.second } / week.size
}
