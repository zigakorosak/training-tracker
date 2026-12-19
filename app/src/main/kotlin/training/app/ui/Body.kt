package training.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import training.app.SessionViewModel
import training.syntax.BodySeries
import training.syntax.Day
import training.syntax.Workspace
import training.syntax.bodyLabel
import training.syntax.bodySeries
import training.syntax.bodyUnit
import training.syntax.fmtNum
import training.syntax.isBodyColumn
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

// Body measurements: bodyweight, waist, arm, … from body/bw-YYYY.md. Numbers only, no verdicts.

private val RANGES = listOf(1 to "1M", 3 to "3M", 6 to "6M", 12 to "1Y", 0 to "All")

/** Columns offered when adding a measurement, in the spec's order. */
private val SUGGESTED = listOf("waist", "hips", "chest", "neck", "arm", "thigh", "calf", "rhr", "sleep")

private fun withUnit(v: Double, unit: String) = fmtNum(round2(v)) + if (unit.isEmpty()) "" else " $unit"
private fun round2(v: Double) = (v * 100).roundToInt() / 100.0

/** "+0.4", "−1.2", "±0". */
private fun signed(v: Double): String {
    val r = round2(v)
    return when {
        r > 0 -> "+" + fmtNum(r)
        r < 0 -> "−" + fmtNum(-r)
        else -> "±0"
    }
}

private fun titleOf(s: BodySeries) = s.label + if (s.unit.isEmpty()) "" else " (${s.unit})"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BodyPage(vm: SessionViewModel, ws: Workspace) {
    val all = remember(ws) { bodySeries(ws) }
    var logging by remember { mutableStateOf(false) }
    if (logging) BodyDialog(all, onDismiss = { logging = false }) { logging = false; vm.logBody(it) }
    if (all.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Nothing in the body log yet.", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Bodyweight, waist, arm and any other measurement you log show here as charts.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { logging = true }) { Text("Log today") }
        }
        return
    }
    val series = all.firstOrNull { it.name == vm.bodyMetric } ?: all.first()
    val now = LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }
    val from = if (vm.bodyMonths == 0) null else now.plusMonths(-vm.bodyMonths.toLong())
    val pts = series.points.filter { from == null || it.first >= from }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
    ) {
        if (all.size > 1) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in all) FilterChip(selected = s.name == series.name, onClick = { vm.showBody(metric = s.name) }, label = { Text(s.label) })
            }
        }
        item {
            Column(Modifier.padding(top = 4.dp)) {
                Segmented(RANGES.map { it.second }, RANGES.indexOfFirst { it.first == vm.bodyMonths }.coerceAtLeast(0)) {
                    vm.showBody(months = RANGES[it].first)
                }
            }
        }
        item {
            val last = series.points.last()
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("Latest", withUnit(last.second, series.unit), last.first.short(), Modifier.weight(1f))
                val week = series.points.filter { it.first.epochDay > last.first.epochDay - 7 }
                Stat(
                    "7-day avg", withUnit(week.sumOf { it.second } / week.size, series.unit),
                    if (week.size == 1) "1 entry" else "${week.size} entries", Modifier.weight(1f),
                )
                Stat(
                    "Change", if (pts.size >= 2) signed(pts.last().second - pts.first().second) else "–",
                    if (pts.size >= 2) "since ${pts.first().first.short()}" else null, Modifier.weight(1f),
                )
            }
        }
        item {
            if (pts.isEmpty()) Text(
                "Nothing logged in this range. The last ${series.label.lowercase()} is from ${series.points.last().first.short()}.",
                style = MaterialTheme.typography.bodyMedium, color = muted, modifier = Modifier.padding(vertical = 24.dp),
            ) else BodyChart(pts, rolling7(series.points).filter { from == null || it.first >= from }, titleOf(series), series.unit)
        }
        item {
            OutlinedButton(onClick = { logging = true }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("Log today") }
        }
        if (pts.isNotEmpty()) {
            item {
                Text(
                    "ENTRIES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                )
            }
            val rows = pts.indices.reversed().map { i -> Triple(pts[i].first, pts[i].second, if (i > 0) pts[i].second - pts[i - 1].second else null) }
            items(rows) { (day, v, diff) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(day.pretty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (diff != null) Text(signed(diff), style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(end = 16.dp))
                    Text(withUnit(v, series.unit), style = MaterialTheme.typography.titleSmall)
                }
                HorizontalDivider(thickness = hairline, color = lineColor())
            }
        }
    }
}

/**
 * One measurement over time: entries thin and muted, the 7-day average as the line. Dates are spaced by time, not by entry, so a
 * gap in logging shows as a gap. A 2 dp line; markers while there are few enough to tell apart; tap or
 * drag to read a point. Recessive guides at the lowest and highest value.
 */
@Composable
private fun BodyChart(pts: List<Pair<Day, Double>>, avg: List<Pair<Day, Double>>, title: String, unit: String) {
    val lo = pts.minOf { it.second }
    val hi = pts.maxOf { it.second }
    val entry = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val flat = hi - lo < 1e-6
    val first = pts.first().first.epochDay
    val days = (pts.last().first.epochDay - first).coerceAtLeast(1)
    var picked by remember(pts) { mutableStateOf(pts.lastIndex) }
    val line = MaterialTheme.colorScheme.primary
    val guide = lineColor()
    val surface = MaterialTheme.colorScheme.background
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        val p = pts[picked]
        Text(
            "${p.first.short()}: ${withUnit(p.second, unit)}" + (avg.getOrNull(picked)?.let { " · 7-day avg ${withUnit(it.second, unit)}" } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(
                Modifier.height(180.dp).padding(end = 6.dp),
                verticalArrangement = if (flat) Arrangement.Center else Arrangement.SpaceBetween,
            ) {
                Text(fmtNum(round2(hi)), style = MaterialTheme.typography.labelSmall, color = muted)
                if (!flat) Text(fmtNum(round2(lo)), style = MaterialTheme.typography.labelSmall, color = muted)
            }
            // the x of each point, from its date; the nearest one to a touch is picked
            fun xOf(i: Int, pad: Float, w: Float) =
                if (pts.size == 1) pad + w / 2 else pad + w * (pts[i].first.epochDay - first).toFloat() / days
            fun nearest(x: Float, width: Float, pad: Float): Int {
                val w = width - 2 * pad
                return pts.indices.minBy { abs(xOf(it, pad, w) - x) }
            }
            Canvas(
                Modifier.weight(1f).height(180.dp)
                    .pointerInput(pts) { detectTapGestures { o -> picked = nearest(o.x, size.width.toFloat(), 8.dp.toPx()) } }
                    .pointerInput(pts) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            picked = nearest(change.position.x, size.width.toFloat(), 8.dp.toPx())
                        }
                    },
            ) {
                val pad = 8.dp.toPx()
                val w = size.width - 2 * pad
                val h = size.height - 2 * pad
                fun at(i: Int) = Offset(
                    xOf(i, pad, w),
                    if (flat) size.height / 2 else pad + (h * (1 - (pts[i].second - lo) / (hi - lo))).toFloat(),
                )
                if (flat) drawLine(guide, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
                else {
                    drawLine(guide, Offset(0f, pad), Offset(size.width, pad), 1.dp.toPx())
                    drawLine(guide, Offset(0f, pad + h), Offset(size.width, pad + h), 1.dp.toPx())
                }
                // entries: a thin muted line and small dots; the 7-day average over them
                for (i in 1..pts.lastIndex) drawLine(entry, at(i - 1), at(i), 1.dp.toPx())
                if (pts.size <= 40 || pts.size == 1) for (i in pts.indices) drawCircle(entry, 2.5.dp.toPx(), at(i))
                for (i in 1..avg.lastIndex.coerceAtMost(pts.lastIndex)) {
                    fun a(j: Int) = Offset(at(j).x, if (flat) size.height / 2 else pad + (h * (1 - (avg[j].second - lo) / (hi - lo))).toFloat())
                    drawLine(line, a(i - 1), a(i), 2.dp.toPx(), cap = StrokeCap.Round)
                }
                drawCircle(surface, 6.dp.toPx(), at(picked))
                drawCircle(line, 4.dp.toPx(), at(picked))
                drawCircle(line, 8.dp.toPx(), at(picked), style = Stroke(2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendKey(entry, dot = true, "Entries")
            LegendKey(line, dot = false, "7-day avg")
        }
        Row(Modifier.fillMaxWidth().padding(start = 28.dp)) {
            Text(pts.first().first.short(), style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.weight(1f))
            if (pts.size > 1) Text(pts.last().first.short(), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

/** Legend entry: a small dot or a short line in the mark's colour, the name in text colour. */
@Composable
private fun LegendKey(color: androidx.compose.ui.graphics.Color, dot: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.padding(end = 6.dp).height(8.dp).width(14.dp)) {
            if (dot) drawCircle(color, 2.5.dp.toPx(), center)
            else drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), cap = StrokeCap.Round)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** For each entry, the mean of the entries in the 7 days up to it. */
internal fun rolling7(points: List<Pair<Day, Double>>): List<Pair<Day, Double>> = points.map { (d, _) ->
    val week = points.filter { it.first.epochDay in (d.epochDay - 6)..d.epochDay }
    d to week.sumOf { it.second } / week.size
}

/**
 * Today's body log: a field for bodyweight and for every other measurement logged before, plus any new
 * one. Fields start empty with the last value as a hint, so nothing is logged again unless typed; empty
 * fields are left out.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BodyDialog(series: List<BodySeries>, onDismiss: () -> Unit, onSave: (Map<String, Double>) -> Unit) {
    val byName = remember(series) { series.associateBy { it.name } }
    val names = remember(series) { mutableStateListOf<String>().apply { add("bw"); addAll(series.map { it.name }.filter { it != "bw" }) } }
    val texts = remember(series) { mutableStateMapOf<String, String>() }
    var adding by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    // the keypad opens on bodyweight straight away, no tap on the field needed
    val first = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150) // the dialog's window has to be up before it can take focus
        runCatching { first.requestFocus() }
        keyboard?.show()
    }
    fun parse(n: String): Double? = texts[n]?.trim()?.replace(',', '.')?.toDoubleOrNull()
        ?.takeIf { if (n == "bw") it in 20.0..400.0 else it > 0 && it < 100000 }
    val filled = names.filter { !texts[it].isNullOrBlank() }
    val bad = filled.filter { parse(it) == null }
    fun add(n: String) {
        val name = n.trim().lowercase()
        if (isBodyColumn(name) && name !in names) names += name
        adding = false; newName = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Body log today") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((k, n) in names.withIndex()) {
                    val unit = bodyUnit(n)
                    val lastField = k == names.lastIndex
                    val last = byName[n]?.points?.lastOrNull()
                    OutlinedTextField(
                        value = texts[n] ?: "", onValueChange = { texts[n] = it }, singleLine = true,
                        label = { Text(bodyLabel(n) + if (unit.isEmpty()) "" else " ($unit)") },
                        placeholder = last?.let { { Text(fmtNum(round2(it.second))) } },
                        isError = n in bad,
                        supportingText = last?.let { { Text("Last: ${withUnit(it.second, unit)} · ${it.first.short()}") } },
                        // Next moves to the following field; Done on the last one saves
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = if (lastField) ImeAction.Done else ImeAction.Next),
                        keyboardActions = if (lastField) KeyboardActions(onDone = { if (filled.isNotEmpty() && bad.isEmpty()) onSave(filled.associateWith { parse(it)!! }) }) else KeyboardActions.Default,
                        modifier = if (k == 0) Modifier.fillMaxWidth().focusRequester(first) else Modifier.fillMaxWidth(),
                    )
                }
                if (!adding) TextButton(onClick = { adding = true }) { Text("Add a measurement") }
                else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (s in SUGGESTED.filter { it !in names }) AssistChip(onClick = { add(s) }, label = { Text(bodyLabel(s)) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName, onValueChange = { newName = it }, singleLine = true,
                            label = { Text("Other (one word)") },
                            isError = newName.isNotBlank() && !isBodyColumn(newName.trim()),
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { add(newName) }, enabled = isBodyColumn(newName.trim())) { Text("Add") }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(filled.associateWith { parse(it)!! }) },
                enabled = filled.isNotEmpty() && bad.isEmpty(),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
