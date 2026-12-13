package training.app.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Intent
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.ui.platform.LocalContext
import training.app.ProgressSummary
import training.app.Screen
import training.app.SessionViewModel
import training.syntax.Day
import training.syntax.HistoryRow
import training.syntax.Workspace
import training.syntax.fmtNum
import training.syntax.history
import training.syntax.loggedExercises
import training.syntax.programRuns
import training.syntax.weeklyVolume
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

// History and progress. Numbers only: nothing here labels a lift as stalled or suggests a change.

/** Home screen card that opens History. */
@Composable
internal fun ProgressItem(p: ProgressSummary, onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(24.dp),
        colors = outlinedCardColors(),
        border = BorderStroke(hairline, lineColor()),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("History and progress", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "${p.weekSets} hard sets this week",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text("RECENT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(
                p.recent.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistoryScreen(vm: SessionViewModel, s: Screen.History) {
    val exercise = s.exercise
    if (exercise != null) {
        BackHandler { vm.closeExercise() }
        ExerciseScreen(s.ws, exercise, onBack = { vm.closeExercise() })
        return
    }
    BackHandler { vm.home() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("History", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = { vm.home() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SecondaryTabRow(selectedTabIndex = s.tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(s.tab == 0, onClick = { vm.historyTab(0) }, text = { Text("Exercises") })
                Tab(s.tab == 1, onClick = { vm.historyTab(1) }, text = { Text("Volume") })
                Tab(s.tab == 2, onClick = { vm.historyTab(2) }, text = { Text("Combined") })
            }
            when (s.tab) {
                0 -> ExerciseList(s.ws) { vm.openExercise(it) }
                1 -> VolumePage(s.ws)
                else -> CombinedPage(vm, s.ws)
            }
        }
    }
}

// ---- exercise list -------------------------------------------------------------------------------

private data class ExerciseSummary(val name: String, val last: Day, val sessions: Int, val bestE1rm: Double?)

@Composable
private fun ExerciseList(ws: Workspace, onOpen: (String) -> Unit) {
    val all = remember(ws) {
        loggedExercises(ws).map { (name, last) ->
            val rows = history(ws, name).filter { it.counted }
            ExerciseSummary(name, last, rows.size, rows.mapNotNull { it.best?.e1rm }.maxOrNull())
        }
    }
    var query by remember { mutableStateOf("") }
    val shown = all.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            OutlinedTextField(
                query, { query = it },
                placeholder = { Text("Find an exercise") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
        if (shown.isEmpty()) item {
            Text(
                if (all.isEmpty()) "Nothing logged yet." else "No exercise matches.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
        items(shown, key = { it.name }) { e ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(e.name) }.padding(vertical = 12.dp)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    listOfNotNull(
                        "last ${e.last.pretty()}",
                        if (e.sessions == 1) "1 session" else "${e.sessions} sessions",
                        e.bestE1rm?.let { "best e1RM ${fmtNum(it.roundToInt().toDouble())} kg" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(thickness = hairline, color = lineColor())
        }
    }
}

// ---- one exercise --------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExerciseScreen(ws: Workspace, name: String, onBack: () -> Unit) {
    val rows = remember(ws, name) { history(ws, name) }
    val counted = rows.filter { it.counted && it.best != null }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(ws.canonical(name), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            item {
                val best = counted.maxByOrNull { it.best!!.e1rm }
                val heaviest = counted.maxByOrNull { it.best!!.load }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stat("Sessions", "${rows.count { it.counted }}", null, Modifier.weight(1f))
                    Stat("Best e1RM", best?.let { "${fmtNum(it.best!!.e1rm.roundToInt().toDouble())} kg" } ?: "–", best?.date?.short(), Modifier.weight(1f))
                    Stat("Heaviest", heaviest?.let { "${fmtNum(it.best!!.load)} × ${it.best!!.reps}" } ?: "–", heaviest?.date?.short(), Modifier.weight(1f))
                }
            }
            if (counted.size >= 2) item { E1rmChart(counted) }
            item {
                Text(
                    "SESSIONS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                )
            }
            items(rows.asReversed()) { r -> HistoryRowItem(r) }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, sub: String?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HistoryRowItem(r: HistoryRow) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.date.pretty(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (!r.counted) Pill("Not counted")
        }
        r.line.result?.let { Text(resultText(it), style = MaterialTheme.typography.bodyMedium, color = if (r.counted) MaterialTheme.colorScheme.onSurface else muted) }
        r.best?.let {
            Text(
                "best ${fmtNum(it.load)} kg × ${it.reps} · e1RM ${fmtNum(it.e1rm.roundToInt().toDouble())} kg",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        }
    }
    HorizontalDivider(thickness = hairline, color = lineColor())
}

/**
 * Estimated 1RM of each session's best set: one series, so no legend; a 2 dp line, 8 dp markers,
 * recessive guides at the lowest and highest value. Tap a point to read it.
 */
@Composable
private fun E1rmChart(rows: List<HistoryRow>) {
    val values = rows.map { it.best!!.e1rm }
    val lo = values.min()
    val hi = values.max()
    // a flat series (the same e1RM every time) sits in the middle on one guide
    val flat = hi - lo < 0.5
    var picked by remember(rows) { mutableStateOf(rows.lastIndex) }
    val line = MaterialTheme.colorScheme.primary
    val guide = lineColor()
    val surface = MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text("Estimated 1RM per session (kg)", style = MaterialTheme.typography.titleSmall)
        val p = rows[picked]
        Text(
            "${p.date.short()}: ${fmtNum(p.best!!.load)} × ${p.best!!.reps} · e1RM ${fmtNum(p.best!!.e1rm.roundToInt().toDouble())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(
                Modifier.height(160.dp).padding(end = 6.dp),
                verticalArrangement = if (flat) Arrangement.Center else Arrangement.SpaceBetween,
            ) {
                Text(fmtNum(hi.roundToInt().toDouble()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!flat) Text(fmtNum(lo.roundToInt().toDouble()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(
                Modifier.weight(1f).height(160.dp).pointerInput(rows) {
                    detectTapGestures { o ->
                        val step = if (rows.size > 1) (size.width - 16.dp.toPx()) / (rows.size - 1) else 0f
                        picked = ((o.x - 8.dp.toPx()) / step).roundToInt().coerceIn(0, rows.lastIndex)
                    }
                },
            ) {
                val pad = 8.dp.toPx()
                val w = size.width - 2 * pad
                val h = size.height - 2 * pad
                val span = (hi - lo).takeIf { !flat } ?: 1.0
                fun at(i: Int) = Offset(
                    pad + if (rows.size > 1) w * i / (rows.size - 1) else w / 2,
                    if (flat) size.height / 2 else pad + (h * (1 - (values[i] - lo) / span)).toFloat(),
                )
                if (flat) drawLine(guide, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
                else {
                    drawLine(guide, Offset(0f, pad), Offset(size.width, pad), 1.dp.toPx())
                    drawLine(guide, Offset(0f, pad + h), Offset(size.width, pad + h), 1.dp.toPx())
                }
                for (i in 1..rows.lastIndex) drawLine(line, at(i - 1), at(i), 2.dp.toPx())
                for (i in rows.indices) {
                    // a surface ring keeps overlapping markers apart
                    drawCircle(surface, 6.dp.toPx(), at(i))
                    drawCircle(line, 4.dp.toPx(), at(i))
                }
                drawCircle(line, 8.dp.toPx(), at(picked), style = Stroke(2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 28.dp)) {
            Text(rows.first().date.short(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(rows.last().date.short(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---- weekly volume -------------------------------------------------------------------------------

private const val WEEKS = 8

@Composable
private fun VolumePage(ws: Workspace) {
    val all = remember(ws) { weeklyVolume(ws).associateBy { it.week } }
    val now = remember { LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }.weekStart() }
    // the window ends this week; with nothing logged in it, at the last week with sets
    var end by remember(ws) {
        val recent = (0 until WEEKS).any { all[now.plusDays(-7L * it)] != null }
        mutableStateOf(if (recent || all.isEmpty()) now else all.keys.max())
    }
    val weeks = (WEEKS - 1 downTo 0).map { end.plusDays(-7L * it) }
    val tags = weeks.flatMap { all[it]?.sets?.keys ?: emptySet() }.toSet()
    val rows = tags.map { t -> t to weeks.map { all[it]?.sets?.get(t) ?: 0 } }
        .sortedWith(compareByDescending<Pair<String, List<Int>>> { it.second.last() }.thenByDescending { it.second.sum() })
    val untagged = weeks.flatMap { all[it]?.untagged?.entries ?: emptySet() }
        .groupBy({ it.key }, { it.value }).mapValues { it.value.sum() }.entries.sortedByDescending { it.value }
    val top = rows.maxOfOrNull { r -> r.second.max() }?.coerceAtLeast(1) ?: 1
    val first = all.keys.minOrNull()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hard sets per muscle", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "$WEEKS weeks, ${weeks.first().short()} to ${weeks.last().plusDays(6).short()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { end = end.plusDays(-7L * WEEKS) }, enabled = first != null && weeks.first() > first) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Earlier weeks")
                }
                IconButton(onClick = { end = minOf(now, end.plusDays(7L * WEEKS)) }, enabled = end < now) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Later weeks")
                }
            }
            Text(
                (if (end == now) "The number is this week" else "The number is the week of ${end.short()}") + ". Tap a row for each week.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (rows.isEmpty()) item {
            Text(
                if (all.isEmpty()) "No tagged sets yet. Tag exercises with #muscle in the program or log to count them."
                else "No tagged sets in these weeks.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(rows, key = { it.first }) { (tag, counts) -> VolumeRow(tag, counts, top, weeks) }
        if (untagged.isNotEmpty()) item {
            Text(
                "Not tagged: " + untagged.joinToString(", ") { "${it.key} (${it.value})" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun VolumeRow(tag: String, counts: List<Int>, top: Int, weeks: List<Day>) {
    var open by remember { mutableStateOf(false) }
    val bar = MaterialTheme.colorScheme.primary
    val empty = lineColor()
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tag.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Canvas(Modifier.weight(1f).height(28.dp)) {
                val gap = 2.dp.toPx()
                val w = (size.width - gap * (counts.size - 1)) / counts.size
                counts.forEachIndexed { i, n ->
                    val x = i * (w + gap)
                    if (n == 0) drawRect(empty, Offset(x, size.height - 1.dp.toPx()), Size(w, 1.dp.toPx()))
                    else {
                        val h = (size.height * n / top).coerceAtLeast(2.dp.toPx())
                        drawRoundRect(bar.copy(alpha = if (i == counts.lastIndex) 1f else 0.55f), Offset(x, size.height - h), Size(w, h), CornerRadius(2.dp.toPx()))
                    }
                }
            }
            Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterEnd) {
                Text("${counts.last()}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        if (open) Text(
            weeks.zip(counts).joinToString("   ") { (d, n) -> "${d.short()}: $n" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    HorizontalDivider(thickness = hairline, color = lineColor())
}

/** "21 Aug", with the year when it is not this year. */
private fun Day.short(): String {
    val d = LocalDate.of(year, month, day)
    return "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}" +
        if (d.year != LocalDate.now().year) " ${d.year % 100}" else ""
}

// ---- combined log --------------------------------------------------------------------------------

/** One date range to offer: all logs, or a run of one program. */
private data class Range(val label: String, val detail: String, val from: Day, val to: Day)

@Composable
private fun CombinedPage(vm: SessionViewModel, ws: Workspace) {
    // program runs look at every session, so they are worked out off the main thread
    val loaded by produceState<List<Range>?>(null, ws) { value = withContext(Dispatchers.Default) {
        val first = ws.sessions.firstOrNull()?.date
        val last = ws.sessions.lastOrNull()?.date
        val runs = programRuns(ws).reversed().map { r ->
            val n = if (r.sessions == 1) "1 session" else "${r.sessions} sessions"
            Range(r.label, "${r.from.short()} to ${r.to.short()} · $n" + if (r.program == null) " · no program file" else "", r.from, r.to)
        }
        listOfNotNull(if (first != null && last != null) Range("All logs", "${first.short()} to ${last.short()}", first, last) else null) + runs
    } }
    val ranges = loaded ?: return
    if (ranges.isEmpty()) {
        Text("Nothing logged yet.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    var from by remember(ws) { mutableStateOf(ranges.first().from) }
    var to by remember(ws) { mutableStateOf(ranges.first().to) }
    var picking by remember { mutableStateOf<Boolean?>(null) } // true: from, false: to
    var written by remember(ws) { mutableStateOf<Pair<String, String>?>(null) }
    val context = LocalContext.current

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                "Every session between two dates in one file, with the next session, maxes and last weights at the end of the range on top.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.weight(1f)) { Text(from.toString()) }
                Text("to")
                OutlinedButton(onClick = { picking = false }, modifier = Modifier.weight(1f)) { Text(to.toString()) }
            }
            Button(
                onClick = { vm.writeCombined(from, to) { path, text -> written = path to text } },
                enabled = from <= to,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) { Text("Create combined log") }
            written?.let { (path, text) ->
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Saved $path", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                            .putExtra(Intent.EXTRA_SUBJECT, path.substringAfterLast('/'))
                        context.startActivity(Intent.createChooser(send, null))
                    }) { Text("Share") }
                }
            }
            Text(
                "RANGES",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
        items(ranges) { r ->
            val selected = r.from == from && r.to == to
            Card(
                onClick = { from = r.from; to = r.to; written = null },
                shape = RoundedCornerShape(16.dp),
                colors = outlinedCardColors(),
                border = BorderStroke(if (selected) 2.dp else hairline, if (selected) MaterialTheme.colorScheme.primary else lineColor()),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(r.label, fontWeight = FontWeight.SemiBold)
                    Text(r.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Text(
                "The file goes in generated/; making it again replaces it. It is never read back, so nothing counts twice.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }

    picking?.let { isFrom ->
        DayPicker(if (isFrom) from else to, onDismiss = { picking = null }) { d ->
            if (isFrom) from = d else to = d
            written = null
            picking = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(initial: Day, onDismiss: () -> Unit, onPick: (Day) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.epochDay * 86_400_000L)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick(Day.fromEpochDay(it / 86_400_000L)) } ?: onDismiss() }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}
