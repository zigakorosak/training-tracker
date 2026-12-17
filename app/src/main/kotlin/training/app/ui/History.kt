package training.app.ui

import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import training.syntax.VolumeNumber
import training.syntax.VolumePeriod
import training.syntax.VolumeRange
import training.syntax.volumeTable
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import training.app.Screen
import training.app.SessionViewModel
import training.syntax.Day
import training.syntax.HistoryRow
import training.syntax.Workspace
import training.syntax.fmtNum
import training.syntax.history
import training.syntax.loggedExercises
import training.syntax.programRuns
import training.syntax.volume
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

// History and progress. Numbers only: nothing here labels a lift as stalled or suggests a change.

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
    // swipe left and right between the tabs
    val pager = rememberPagerState(initialPage = s.tab) { 4 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { vm.historyTab(pager.currentPage) }
    // a widget can ask for another tab while History is open
    LaunchedEffect(s.tab) { if (pager.currentPage != s.tab) pager.scrollToPage(s.tab) }
    val snackbar = remember { SnackbarHostState() }
    NoticeEffect(vm, snackbar)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("History", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = { vm.home() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SecondaryTabRow(
                selectedTabIndex = pager.currentPage,
                containerColor = MaterialTheme.colorScheme.background,
                divider = { HorizontalDivider(thickness = hairline, color = lineColor()) },
            ) {
                listOf("Exercises", "Volume", "Body", "Combined").forEachIndexed { i, label ->
                    Tab(
                        pager.currentPage == i,
                        onClick = { scope.launch { pager.animateScrollToPage(i) } },
                        text = { Text(label) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                when (page) {
                    0 -> ExerciseList(s.ws) { vm.openExercise(it) }
                    1 -> VolumePage(vm, s.ws)
                    2 -> BodyPage(vm, s.ws)
                    else -> CombinedPage(vm, s.ws)
                }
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
internal fun Stat(label: String, value: String, sub: String?, modifier: Modifier = Modifier) {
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

// ---- volume ---------------------------------------------------------------------------------------

private fun LocalDate.toDay() = Day(year, monthValue, dayOfMonth)
private fun Day.toLocal(): LocalDate = LocalDate.of(year, month, day)

/** "12 Dec", "Dec 26" for a month; with the year when it is not this year. */
private fun VolumePeriod.label(d: Day): String {
    val l = d.toLocal()
    val month = l.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    return if (this == VolumePeriod.MONTH) month + if (l.year == LocalDate.now().year) "" else " ${l.year % 100}" else d.short()
}

@Composable
private fun VolumePage(vm: SessionViewModel, ws: Workspace) {
    val v = vm.volumeRange
    val all = remember(ws, v.period) { volume(ws) { v.period.start(it) }.associateBy { it.week } }
    val today = LocalDate.now().toDay()
    // the range ends today; with nothing logged in it, on the last day with sets. Kept when the choice changes.
    var end by remember(ws) {
        val recent = all.isEmpty() || volumeTable(ws, v, today, all).rows.isNotEmpty()
        mutableStateOf(if (recent) today else v.period.plus(all.keys.max(), 1).plusDays(-1))
    }
    var choosing by remember { mutableStateOf(false) }
    val table = volumeTable(ws, v, end, all, withEasy = vm.volumeAll)
    val periods = table.periods
    val top = table.rows.maxOfOrNull { r -> r.totals.max() }?.coerceAtLeast(1) ?: 1
    val firstLogged = all.keys.minOrNull()
    val atNow = end >= today
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // the heading opens the choice of periods and range
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { choosing = true }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (vm.volumeAll) "All sets per muscle" else "Hard sets per muscle", style = MaterialTheme.typography.titleSmall)
                        Text(
                            v.describe() + (periods.firstOrNull()?.let { "\n${it.short()} to ${end.short()}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Default.DateRange, "Choose periods and range", tint = MaterialTheme.colorScheme.primary)
                }
                if (v.length > 0) {
                    IconButton(onClick = { end = v.shiftEnd(end, -1) }, enabled = firstLogged != null && periods.first() > firstLogged) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Earlier")
                    }
                    IconButton(onClick = { end = minOf(today, v.shiftEnd(end, 1)) }, enabled = !atNow) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Later")
                    }
                }
            }
            Column(Modifier.padding(top = 8.dp)) {
                Segmented(listOf("Hard sets", "All sets"), if (vm.volumeAll) 1 else 0) { vm.showAllSets(it == 1) }
            }
            if (vm.volumeAll) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                VolumeKey(MaterialTheme.colorScheme.primary, "Hard sets")
                VolumeKey(MaterialTheme.colorScheme.tertiary, "Not counted (nocount)")
            }
            Text(
                "The number is ${v.number.describe(v.period, atNow)}. Tap a row for every ${v.period.one}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
        }
        if (table.rows.isEmpty()) item {
            Text(
                if (all.isEmpty()) "Nothing tagged yet. Add a muscle tag like #chest to an exercise in the program or the log to count its sets here."
                else "No tagged sets in this range.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(table.rows, key = { it.tag }) { r -> VolumeRow(r.tag, r.counts, r.easy, top, periods, v) }
        if (table.untagged.isNotEmpty()) item {
            Text(
                "No muscle tag: " + table.untagged.joinToString(", ") { "${it.first} (${it.second})" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
    if (choosing) VolumeSheet(v, end, today, onEnd = { end = it }, onDismiss = { choosing = false }) { vm.setVolume(it) }
}

/** Legend entry: a small square in the bar's colour, the name in text colour. */
@Composable
private fun VolumeKey(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One muscle: a bar per period, hard sets at the bottom and, in the all-sets view, `nocount` sets stacked on top. */
@Composable
private fun VolumeRow(tag: String, counts: List<Int>, easy: List<Int>, top: Int, periods: List<Day>, v: VolumeRange) {
    var open by remember { mutableStateOf(false) }
    val bar = MaterialTheme.colorScheme.primary
    val easyBar = MaterialTheme.colorScheme.tertiary
    val empty = lineColor()
    val totals = if (easy.isEmpty()) counts else counts.zip(easy) { a, b -> a + b }
    val number = fmtNum(v.number.of(totals))
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tag.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Canvas(Modifier.weight(1f).height(28.dp)) {
                // many bars (daily over months): no gaps, so each stays visible
                val gap = if (size.width / counts.size > 6.dp.toPx()) 2.dp.toPx() else 0f
                val w = (size.width - gap * (counts.size - 1)) / counts.size
                val r = CornerRadius(minOf(2.dp.toPx(), w / 2))
                totals.forEachIndexed { i, n ->
                    val x = i * (w + gap)
                    val alpha = if (i == counts.lastIndex) 1f else 0.55f
                    if (n == 0) { drawRect(empty, Offset(x, size.height - 1.dp.toPx()), Size(w, 1.dp.toPx())); return@forEachIndexed }
                    val h = (size.height * n / top).coerceAtLeast(2.dp.toPx())
                    val hardH = h * counts[i] / n
                    if (counts[i] > 0) drawRoundRect(bar.copy(alpha = alpha), Offset(x, size.height - hardH), Size(w, hardH), r)
                    // nocount sets on top, a 2 dp gap between the two
                    val e = easy.getOrNull(i) ?: 0
                    if (e > 0) {
                        val split = if (counts[i] > 0) gap.coerceAtLeast(1.dp.toPx()) else 0f
                        val eh = (h - hardH - split).coerceAtLeast(1.dp.toPx())
                        drawRoundRect(easyBar.copy(alpha = alpha), Offset(x, size.height - h), Size(w, eh), r)
                    }
                }
            }
            Box(Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
                Text(number, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        if (open) Text(
            periods.indices.filter { totals[it] > 0 || periods.size <= 16 }.joinToString("   ") { i ->
                val e = easy.getOrNull(i) ?: 0
                "${v.period.label(periods[i])}: ${counts[i]}" + if (e > 0) " + $e" else ""
            }.ifEmpty { "Nothing in this range" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    HorizontalDivider(thickness = hairline, color = lineColor())
}

/** What the volume page counts: bars per day, week or month, over which range, ending when, and the number shown. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun VolumeSheet(v: VolumeRange, end: Day, today: Day, onEnd: (Day) -> Unit, onDismiss: () -> Unit, onChange: (VolumeRange) -> Unit) {
    var pickingEnd by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Bars", style = MaterialTheme.typography.labelLarge, color = muted)
            Segmented(VolumePeriod.entries.map { it.adjective }, v.period.ordinal) { onChange(v.copy(period = VolumePeriod.entries[it])) }

            Text("Range", style = MaterialTheme.typography.labelLarge, color = muted, modifier = Modifier.padding(top = 8.dp))
            val presets = listOf(7 to VolumePeriod.DAY, 4 to VolumePeriod.WEEK, 8 to VolumePeriod.WEEK, 3 to VolumePeriod.MONTH, 6 to VolumePeriod.MONTH, 12 to VolumePeriod.MONTH, 0 to VolumePeriod.MONTH)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { (n, u) ->
                    val on = v.length == n && (n == 0 || v.unit == u)
                    FilterChip(
                        selected = on,
                        onClick = { onChange(v.copy(length = n, unit = u)) },
                        label = { Text(if (n == 0) "All" else if (n == 12 && u == VolumePeriod.MONTH) "1 year" else "$n ${u.many}") },
                    )
                }
            }
            // any length: a number and a unit
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedIconButton(onClick = { onChange(v.copy(length = (v.length - 1).coerceAtLeast(1))) }, enabled = v.length > 1) { Text("−") }
                Text(if (v.length == 0) "All" else "${v.length}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(44.dp), textAlign = TextAlign.Center)
                OutlinedIconButton(onClick = { onChange(v.copy(length = (v.length + 1).coerceAtMost(365))) }) { Text("+") }
                Box(Modifier.weight(1f)) {
                    Segmented(VolumePeriod.entries.map { it.many }, v.unit.ordinal) { onChange(v.copy(unit = VolumePeriod.entries[it], length = v.length.coerceAtLeast(1))) }
                }
            }

            Text("Ending", style = MaterialTheme.typography.labelLarge, color = muted, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = end >= today, onClick = { onEnd(today) }, label = { Text("Today") })
                FilterChip(selected = end < today, onClick = { pickingEnd = true }, label = { Text(if (end < today) end.short() else "Pick a day") })
            }

            Text("Number at the end of each row", style = MaterialTheme.typography.labelLarge, color = muted, modifier = Modifier.padding(top = 8.dp))
            Segmented(VolumeNumber.entries.map { if (it == VolumeNumber.LATEST) "This ${v.period.one}" else if (it == VolumeNumber.AVERAGE) "Average" else "Total" }, v.number.ordinal) {
                onChange(v.copy(number = VolumeNumber.entries[it]))
            }
            val n = v.periods(end, null).size
            if (n > 90) Text(
                "$n bars: they get very thin. Weekly or monthly bars read better over a long range.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
        }
    }
    if (pickingEnd) DayPicker(end, onDismiss = { pickingEnd = false }) { d ->
        pickingEnd = false
        onEnd(minOf(today, d))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Segmented(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, l ->
            SegmentedButton(selected = i == selected, onClick = { onPick(i) }, shape = SegmentedButtonDefaults.itemShape(i, labels.size), icon = {}) {
                Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "21 Aug", with the year when it is not this year. */
internal fun Day.short(): String {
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
                "All sessions between two dates in one file. At the top: the next session, maxes and last weights as of the end date.",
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
                "Saved in generated/, replacing an older file for the same dates. The app never reads that folder, so nothing counts twice.",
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
