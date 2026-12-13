package training.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import training.syntax.Day
import training.syntax.Resolver
import training.syntax.Workspace
import training.syntax.programOf
import training.syntax.trained
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * Home-screen widget: the next session of the program last opened, with its first exercises.
 * Tap opens the app. It reads the data folder like the app does, off the main thread, and is
 * refreshed when the app saves a log and every half hour.
 */
class TrainingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        thread {
            try {
                val views = build(context)
                ids.forEach { manager.updateAppWidget(it, views) }
            } finally {
                pending.finish()
            }
        }
    }

    private fun build(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_root, open)
        val (title, session, detail) = runCatching { next(context) }.getOrNull() ?: Triple("Training", "Open the app", "")
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_session, session)
        views.setTextViewText(R.id.widget_detail, detail)
        return views
    }

    /** (program, next session, exercises) or null when there is no folder or program yet. */
    private fun next(context: Context): Triple<String, String, String>? {
        val prefs = Prefs(context)
        val dir = File(prefs.folder ?: return null)
        if (!File(dir, "programs").isDirectory) return null
        val ws = Workspace.load(DataFolder(dir).readAll())
        // as the app: the program last opened, else the one logged last
        val p = ws.programs.firstOrNull { it.file == prefs.program }
            ?: ws.sessions.lastOrNull { it.name != null && trained(it) }?.let { programOf(ws, it) }
            ?: ws.programs.firstOrNull() ?: return null
        val today = LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }
        val n = Resolver(ws, p).next(today)
        val names = n.lines.map { it.name }
        val shown = names.take(3).joinToString(" · ") + if (names.size > 3) "  +${names.size - 3}" else ""
        return Triple(p.name.uppercase(), n.position.session + if (n.deload) " · deload" else "", shown)
    }

    companion object {
        /** Redraws every Training widget, e.g. after a log was saved. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TrainingWidget::class.java))
            if (ids.isEmpty()) return
            context.sendBroadcast(
                Intent(context, TrainingWidget::class.java)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
            )
        }
    }
}
