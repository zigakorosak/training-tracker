package training.app.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import training.app.LineState
import training.app.ProgramCard
import training.app.R
import training.app.RestTimerService
import training.app.Screen
import training.app.SessionViewModel
import training.app.SetEntry
import training.app.Updater
import training.syntax.*
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

// ---- theme ----------------------------------------------------------------------------------------

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (isSystemInDarkTheme()) {
        // true black for AMOLED: pixels off behind everything, cards just lifted off it
        dynamicDarkColorScheme(context).copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceBright = Color(0xFF1C1C1C),
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color.Black,
            surfaceContainer = Color(0xFF0C0C0C), // menus
            surfaceContainerHigh = Color(0xFF121212), // dialogs
            surfaceContainerHighest = Color(0xFF1A1A1A),
            outlineVariant = Color(0xFF2C2C2C),
            outline = Color(0xFF5C5C5C),
        )
    } else {
        dynamicLightColorScheme(context)
    }
    MaterialTheme(colorScheme = colors, content = content)
}

// ---- outlines --------------------------------------------------------------------------------------

private val hairline = 1.dp

@Composable
private fun lineColor() = MaterialTheme.colorScheme.outlineVariant

@Composable
private fun outlinedCardColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background)

// ---- app shell ------------------------------------------------------------------------------------

@Composable
fun App(vm: SessionViewModel, onPickFolder: () -> Unit, onGrantFiles: () -> Unit) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val update by Updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { Updater.check(context) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            update?.let { UpdateBanner(it, Modifier.windowInsetsPadding(WindowInsets.statusBars)) }
            // the banner takes the status bar space; the screen below must not pad for it again
            Box(Modifier.weight(1f).then(if (update != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
                when (val s = screen) {
                    Screen.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    Screen.NeedPermission -> Message(
                        "Training reads and writes your training folder directly, so it needs access to all files.",
                        "Grant access", onGrantFiles,
                    )
                    Screen.PickFolder -> Message(
                        "Pick your training folder: the one with logs, programs and body inside.",
                        "Pick folder", onPickFolder,
                    )
                    is Screen.Problem -> Message(s.message, "Pick another folder", onPickFolder)
                    is Screen.Home -> HomeScreen(vm, s, onPickFolder)
                    is Screen.Session -> SessionScreen(vm, s, onPickFolder)
                }
            }
        }
    }
}

@Composable
private fun UpdateBanner(state: Updater.State, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Surface(color = MaterialTheme.colorScheme.background, modifier = modifier.fillMaxWidth()) {
      Column {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val text = when (state) {
                is Updater.State.Available -> "Version ${state.version} is available"
                is Updater.State.Downloading -> "Downloading ${state.version}… ${state.percent}%"
                is Updater.State.Installing -> "Installing ${state.version}…"
                is Updater.State.Failed -> "Update failed: ${state.message}"
            }
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            when (state) {
                is Updater.State.Available -> {
                    TextButton(onClick = { Updater.dismiss() }) { Text("Later") }
                    Button(onClick = { scope.launch { Updater.install(context, state.version, state.url) } }) { Text("Update") }
                }
                is Updater.State.Failed -> {
                    TextButton(onClick = { Updater.dismiss() }) { Text("Close") }
                    TextButton(onClick = { scope.launch { Updater.install(context, state.version, state.url) } }) { Text("Retry") }
                }
                else -> {}
            }
        }
        HorizontalDivider(thickness = hairline, color = lineColor())
      }
    }
}

@Composable
private fun Message(text: String, button: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onClick) { Text(button) }
    }
}

// ---- formatting: the app shows values, never the log syntax ---------------------------------------

private fun Day.pretty(): String {
    val d = LocalDate.of(year, month, day)
    val today = LocalDate.now()
    return when (val days = ChronoUnit.DAYS.between(d, today)) {
        0L -> "today"
        1L -> "yesterday"
        in 2..6 -> "$days days ago"
        else -> "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}" +
            if (d.year != today.year) " ${d.year}" else ""
    }
}

private fun loadText(l: Load): String = when (l) {
    is Load.Fixed -> l.values.distinct().joinToString(" / ") { fmtNum(it) } + " kg"
    is Load.Bodyweight -> "BW" + (if (l.offset > 0) " + ${fmtNum(l.offset)} kg" else if (l.offset < 0) " − ${fmtNum(-l.offset)} kg" else "")
    is Load.Percent -> "${fmtNum(l.percent)}%"
    is Load.Rpe -> "RPE ${fmtNum(l.rpe)}"
    else -> ""
}

private fun durationText(seconds: Double): String {
    val s = seconds.toInt()
    return if (s >= 60) "%d:%02d".format(s / 60, s % 60) else "${s}s"
}

private fun setText(v: SetResult): String = when (v) {
    SetResult.Missed -> "–"
    is SetResult.Timed -> durationText(v.seconds)
    is SetResult.Distance -> "${fmtNum(v.metres)} m"
    else -> renderSetResult(v)
}

/** "150 kg  ×  5 · 5 · 5" */
private fun resultText(r: Result): String {
    val loads = r.loads.map(::loadText).filter { it.isNotEmpty() }.distinct()
    val sets = r.sets.joinToString(" · ") { setText(it) }
    return (if (loads.isEmpty()) "" else loads.joinToString(" → ") + "  ×  ") + sets
}

/** "3 × 5", "3 × 8–12", "1 × myo 12", "4 × 20 m" */
private fun targetText(p: PrescribedLine): String {
    val s = p.sets ?: return ""
    val targets = s.targets.map { t ->
        when (t) {
            is Target.Reps -> t.reps.toString() + (t.rpeCap?.let { " @ RPE ${fmtNum(it)}" } ?: "")
            is Target.Stages -> "${t.low}–${t.high}"
            is Target.Complex -> t.parts.joinToString("+")
            is Target.Timed -> durationText(t.seconds)
            is Target.Distance -> "${fmtNum(t.metres)} m"
            is Target.RpeTarget -> "RPE ${fmtNum(t.rpe)}"
            is Target.Myo -> "myo ${t.target}"
        }
    }.distinct()
    return "${s.count ?: "?"} × " + targets.joinToString(", ")
}

private fun valueLabel(p: PrescribedLine): String = when (p.sets?.targets?.firstOrNull()) {
    is Target.Timed -> "time"
    is Target.Distance -> "m"
    is Target.Myo -> "reps a+b+c"
    is Target.Complex -> "reps a+b"
    else -> "reps"
}

// ---- home: the programs ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(vm: SessionViewModel, s: Screen.Home, onPickFolder: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it) } }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text("Training", fontWeight = FontWeight.SemiBold)
                        val today = LocalDate.now()
                        Text(
                            today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) + ", " +
                                today.dayOfMonth + " " + today.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Reload files") }, onClick = { menu = false; vm.home() })
                        DropdownMenuItem(text = { Text("Pick another folder") }, onClick = { menu = false; onPickFolder() })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(s.programs, key = { it.file }) { c -> ProgramItem(c) { vm.openProgram(c.file) } }
        }
    }
}

@Composable
private fun ProgramItem(c: ProgramCard, onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(24.dp),
        colors = outlinedCardColors(),
        border = BorderStroke(hairline, if (c.inProgress) MaterialTheme.colorScheme.primary else lineColor()),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (c.inProgress) Pill("In progress", MaterialTheme.colorScheme.primary)
                else if (c.deload) Pill("Deload", MaterialTheme.colorScheme.tertiary)
            }
            Text(
                (c.lastDone?.let { "Last trained ${it.pretty()}" } ?: "Not started") + " · meso ${c.meso}, week ${c.micro}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Text("NEXT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(c.session, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            val shown = c.exercises.take(4)
            Text(
                shown.joinToString(" · ") + if (c.exercises.size > shown.size) "  +${c.exercises.size - shown.size}" else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            // filled only when there is something to get back to
            val content: @Composable RowScope.() -> Unit = {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (c.inProgress) "Resume" else "Start")
            }
            if (c.inProgress) Button(onClick = onOpen, modifier = Modifier.fillMaxWidth(), content = content)
            else OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth(), border = BorderStroke(hairline, MaterialTheme.colorScheme.outline), content = content)
        }
    }
}

/** Outlined label; [color] tints text and outline (muted by default). */
@Composable
private fun Pill(text: String, color: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    val c = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color
    val border = if (color == Color.Unspecified) lineColor() else c.copy(alpha = 0.6f)
    Surface(color = Color.Transparent, contentColor = c, shape = CircleShape, border = BorderStroke(hairline, border), modifier = modifier) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium)
    }
}

// ---- session --------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionScreen(vm: SessionViewModel, s: Screen.Session, onPickFolder: () -> Unit) {
    // the screen stays on while a session is open
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler { vm.home() } // entries stay as a draft
    var menu by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    val pos = s.next.position
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it) } }
    val doneSets = s.lines.sumOf { l -> l.sets.count { it.done } }
    val totalSets = s.lines.sumOf { it.sets.size }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { vm.home() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Programs") } },
                    title = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(pos.session, fontWeight = FontWeight.SemiBold)
                                if (s.next.deload) {
                                    Spacer(Modifier.width(8.dp))
                                    Pill("Deload", MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            Text(
                                "${s.next.program.name} · meso ${pos.meso}, week ${pos.micro}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background,
                    ),
                    actions = {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            s.sessions.filter { it != pos.session }.forEach { name ->
                                DropdownMenuItem(text = { Text("Do $name instead") }, onClick = { menu = false; vm.switchSession(name) })
                            }
                            if (s.sessions.size > 1) HorizontalDivider()
                            DropdownMenuItem(text = { Text("Start over") }, onClick = { menu = false; vm.discardDraft() })
                            DropdownMenuItem(text = { Text("Pick another folder") }, onClick = { menu = false; onPickFolder() })
                        }
                    },
                )
                LinearProgressIndicator(
                    progress = { if (totalSets == 0) 0f else doneSets.toFloat() / totalSets },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    trackColor = lineColor(),
                    drawStopIndicator = {},
                    gapSize = 0.dp,
                )
            }
        },
        bottomBar = { BottomBar(vm, onFinish = { confirmFinish = true }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (s.next.notes.isNotEmpty()) item {
                Text(
                    s.next.notes.joinToString("\n") { it.replaceFirstChar(Char::uppercase) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            itemsIndexed(s.next.lines) { i, p -> LineCard(vm, s, i, p, s.lines[i]) }
        }
    }

    if (confirmFinish) {
        val done = s.lines.count { l -> l.sets.any { it.done } }
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish ${pos.session}?") },
            text = { Text("$done of ${s.lines.size} exercises, $doneSets sets done.") },
            confirmButton = { Button(onClick = { confirmFinish = false; vm.finish() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
        )
    }
}

@Composable
private fun BottomBar(vm: SessionViewModel, onFinish: () -> Unit) {
    val timer by RestTimerService.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer) {
        while (timer != null) {
            now = SystemClock.elapsedRealtime()
            delay(250)
        }
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
      Column {
        HorizontalDivider(thickness = hairline, color = lineColor())
        Row(
            Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val t = timer
            if (t != null) {
                val left = ((t.endsAt - now) / 1000).coerceAtLeast(0)
                Icon(painterResource(R.drawable.ic_timer), null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    "%d:%02d".format(left / 60, left % 60),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
                TextButton(onClick = { vm.startTimer((t.endsAt - now) / 1000 + 30, t.label) }) { Text("+30") }
                IconButton(onClick = { vm.stopTimer() }) { Icon(Icons.Default.Close, "Stop timer") }
            } else {
                Text(
                    "Rest starts when you tick a set",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = onFinish) { Text("Finish") }
        }
      }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineCard(vm: SessionViewModel, s: Screen.Session, i: Int, p: PrescribedLine, l: LineState) {
    val allDone = l.sets.isNotEmpty() && l.sets.all { it.done }
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = outlinedCardColors(),
        border = BorderStroke(hairline, lineColor()),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            // header: group letter (a check when every set is done), name, target
            Row(verticalAlignment = Alignment.CenterVertically) {
                p.source.group?.let { g ->
                    Box(
                        Modifier.size(28.dp).clip(CircleShape)
                            .then(
                                if (allDone) Modifier.background(MaterialTheme.colorScheme.primary)
                                else Modifier.border(hairline, MaterialTheme.colorScheme.outline, CircleShape),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (allDone) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        else Text(g.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(targetText(p), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }

            // what to lift, rest, tempo
            val load = p.load
            val weight = when (load) {
                is ResolvedLoad.Value -> if (p.source.load is Load.Bodyweight) loadText(p.source.load!!)
                    else load.kg.distinct().joinToString(" / ") { fmtNum(it) } + " kg"
                is ResolvedLoad.Choose -> "Pick a weight"
                null -> null
            }
            val chips = listOfNotNull(
                p.source.settings.every?.let { "Every ${durationText(it.seconds.toDouble())}" }
                    ?: p.rest.seconds.takeIf { it > 0 }?.let { "Rest ${durationText(it.toDouble())}" },
                p.miniRest?.let { "Mini-sets ${durationText(it.seconds.toDouble())}" },
                p.stage?.let { "Stage $it" },
                p.source.settings.tempo?.let { "Tempo $it" },
            )
            if (weight != null || chips.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    weight?.let { Pill(it, MaterialTheme.colorScheme.primary) }
                    if (load is ResolvedLoad.Value && p.progressed && p.jump != null) {
                        Pill("+${fmtNum(p.jump!!)} kg", MaterialTheme.colorScheme.tertiary)
                    }
                    chips.forEach { Pill(it) }
                }
            }
            p.last?.let { last ->
                last.line.result?.let { r ->
                    Text(
                        "Last ${last.date.pretty()}:  ${resultText(r)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            if (p.alternatives.isNotEmpty()) {
                Text(
                    "Or " + p.alternatives.joinToString(", ") { it.name },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            p.source.comment?.let {
                Text(
                    it, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                )
            }

            // sets
            Spacer(Modifier.height(12.dp))
            val hasLoad = p.source.load != null && p.source.load !is Load.Rpe
            l.sets.forEachIndexed { j, e ->
                SetRow(
                    number = j + 1, entry = e, hasLoad = hasLoad, valueLabel = valueLabel(p),
                    onLoad = { vm.editSet(i, j, load = it) },
                    onValue = { vm.editSet(i, j, value = it) },
                    onToggle = { vm.toggleDone(i, j) },
                )
                if (j < l.sets.lastIndex) Spacer(Modifier.height(6.dp))
            }
            l.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }

            // double progression: every set hit its target → go up next time or hold
            if (vm.allTargetsHit(s, i)) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("All reps hit", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    FilterChip(selected = !l.hold, onClick = { vm.setHold(i, false) }, label = { Text("Go up") })
                    FilterChip(selected = l.hold, onClick = { vm.setHold(i, true) }, label = { Text("Hold") })
                }
            }

            // actions
            var noteOpen by remember { mutableStateOf(l.note.isNotEmpty()) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                SmallAction("− Set") { vm.removeSet(i) }
                SmallAction("+ Set") { vm.addSet(i) }
                if (!noteOpen) SmallAction("Note") { noteOpen = true }
                Spacer(Modifier.weight(1f))
                p.miniRest?.let { r -> SmallAction("Mini ${durationText(r.seconds.toDouble())}") { vm.startTimer(r.seconds.toLong(), "Mini-set: ${p.name}") } }
            }
            if (noteOpen) {
                OutlinedTextField(
                    value = l.note, onValueChange = { vm.setNote(i, it) }, placeholder = { Text("Note") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                )
            }
        }
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SetRow(
    number: Int,
    entry: SetEntry,
    hasLoad: Boolean,
    valueLabel: String,
    onLoad: (String) -> Unit,
    onValue: (String) -> Unit,
    onToggle: () -> Unit,
) {
    val bg by animateColorAsState(
        if (entry.done) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent,
        label = "set",
    )
    val edge by animateColorAsState(
        if (entry.done) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else lineColor(),
        label = "edge",
    )
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(bg).border(hairline, edge, shape)
            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
        if (hasLoad) {
            NumberField(entry.load, onLoad, "kg", Modifier.weight(1f))
            Text("×", Modifier.padding(horizontal = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        NumberField(entry.value, onValue, valueLabel, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        OutlinedIconToggleButton(
            checked = entry.done,
            onCheckedChange = { onToggle() },
            border = if (entry.done) null else BorderStroke(hairline, MaterialTheme.colorScheme.outline),
            colors = IconButtonDefaults.outlinedIconToggleButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                checkedContainerColor = MaterialTheme.colorScheme.primary,
                checkedContentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) { Icon(Icons.Default.Check, "Done") }
    }
}

/** Borderless field: the value large, its unit small underneath. */
@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val numeric = label in setOf("kg", "reps", "m") && value.none { it.isLetter() }
    Column(modifier) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
