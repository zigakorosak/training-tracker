package training.app.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import training.app.LineState
import training.app.ProgramCard
import training.app.R
import training.app.RestTimerService
import training.app.Screen
import training.app.SessionViewModel
import training.app.SetEntry
import training.app.Step
import training.app.blocks
import training.app.focusSteps
import training.app.innerRest
import training.app.ladderOf
import training.app.setLabel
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
        // wallpaper colours need Android 12; Android 11 gets the plain Material scheme
        (if (Build.VERSION.SDK_INT >= 31) dynamicDarkColorScheme(context) else darkColorScheme()).copy(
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
        if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(context) else lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

// ---- outlines --------------------------------------------------------------------------------------

internal val hairline = 1.dp

@Composable
internal fun lineColor() = MaterialTheme.colorScheme.outlineVariant

@Composable
internal fun outlinedCardColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background)

// ---- app shell ------------------------------------------------------------------------------------

@Composable
fun App(vm: SessionViewModel, onPickFolder: () -> Unit, onPickBackupFolder: () -> Unit, onGrantFiles: () -> Unit) {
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
                        "Training keeps your training as plain files in a folder you choose. To read and write them, it needs access to all files.",
                        "Grant access", onGrantFiles,
                    )
                    Screen.PickFolder -> Message(
                        "Pick your training folder: the one that holds the programs, logs and body folders.",
                        "Pick folder", onPickFolder,
                    )
                    is Screen.Problem -> Message(s.message, "Pick another folder", onPickFolder)
                    is Screen.Home -> HomeScreen(vm, s)
                    Screen.Settings -> SettingsScreen(vm, onPickFolder, onPickBackupFolder)
                    is Screen.Session -> SessionScreen(vm, s)
                    is Screen.History -> HistoryScreen(vm, s)
                    is Screen.Maxes -> MaxesScreen(vm, s)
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

internal fun Day.pretty(): String {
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

internal fun loadText(l: Load): String = when (l) {
    is Load.Fixed -> l.values.distinct().joinToString(" / ") { fmtNum(it) } + " kg"
    is Load.Bodyweight -> "BW" + (if (l.offset > 0) " + ${fmtNum(l.offset)} kg" else if (l.offset < 0) " − ${fmtNum(-l.offset)} kg" else "")
    is Load.Percent -> "${fmtNum(l.percent)}%"
    is Load.Percents -> l.values.map { it.percent }.distinct().joinToString(" / ") { fmtNum(it) } + "%"
    is Load.Rpe -> "RPE ${fmtNum(l.rpe)}"
    else -> ""
}

internal fun durationText(seconds: Double): String {
    val s = seconds.toInt()
    return if (s >= 60) "%d:%02d".format(s / 60, s % 60) else "${s}s"
}

internal fun setText(v: SetResult): String = when (v) {
    SetResult.Missed -> "–"
    is SetResult.Timed -> durationText(v.seconds)
    is SetResult.Distance -> "${fmtNum(v.metres)} m"
    else -> renderSetResult(v)
}

/** "150 kg  ×  5 · 5 · 5" */
internal fun resultText(r: Result): String {
    val loads = r.loads.map(::loadText).filter { it.isNotEmpty() }.distinct()
    val sets = r.sets.joinToString(" · ") { setText(it) }
    return (if (loads.isEmpty()) "" else loads.joinToString(" → ") + "  ×  ") + sets
}

/** "100 kg", "60 / 65 kg", "Bodyweight + 10 kg", "Pick a weight", or null without a load. */
private fun weightText(p: PrescribedLine): String? = if (p.source.load is Load.Bodyweight) loadText(p.source.load!!) else when (val load = p.load) {
    is ResolvedLoad.Value -> load.kg.distinct().joinToString(" / ") { fmtNum(it) } + " kg"
    is ResolvedLoad.Choose -> "Pick a weight"
    null -> null
}

/** Elapsed time as 4:05 or 1:02:05. */
internal fun clockText(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600; val m = s % 3600 / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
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
            is Target.Ladder -> ladderText(t.rungs)
            is Target.Max -> "max reps"
            is Target.OpenTimed -> "open time"
        }
    }.distinct()
    return "${s.count ?: "?"} × " + targets.joinToString(", ")
}

private fun valueLabel(p: PrescribedLine): String = when (p.sets?.targets?.firstOrNull()) {
    is Target.Timed, is Target.OpenTimed -> "time"
    is Target.Distance -> "m"
    is Target.Myo -> "reps a+b+c"
    is Target.Complex -> "reps a+b"
    else -> "reps"
}

// ---- home: one program, bodyweight, history -------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(vm: SessionViewModel, s: Screen.Home) {
    var menu by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        val m = s.message ?: return@LaunchedEffect
        if (s.maxesHint) {
            val r = snackbar.showSnackbar(m, actionLabel = "Maxes", duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) vm.openMaxes(s.selected)
        } else snackbar.showSnackbar(m)
    }
    NoticeEffect(vm, snackbar)
    if (vm.askBodyweight) BodyDialog(vm.bodyNow(), onDismiss = { vm.askBodyweight = false }) { vm.askBodyweight = false; vm.logBody(it) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text("Training", fontWeight = FontWeight.SemiBold)
                        val today = LocalDate.now()
                        val locale = LocalConfiguration.current.locales[0]
                        Text(
                            today.dayOfWeek.getDisplayName(TextStyle.FULL, locale) + ", " +
                                today.dayOfMonth + " " + today.month.getDisplayName(TextStyle.FULL, locale),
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
                        DropdownMenuItem(text = { Text("Maxes") }, onClick = { menu = false; vm.openMaxes(s.selected) })
                        DropdownMenuItem(text = { Text("Back up now") }, enabled = !vm.backingUp, onClick = { menu = false; vm.backup() })
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; vm.openSettings() })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // pull down: read the folder again and look for a new app version, both at once
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    val update = coroutineScope {
                        launch { vm.refreshHome() }
                        async { Updater.check(context, force = true) }.await()
                    }
                    refreshing = false
                    snackbar.showSnackbar(if (update != null) "Files reloaded. Version $update is available" else "Files reloaded. The app is up to date")
                }
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "program") {
                    ProgramItem(
                        s.program, s.programs,
                        onSelect = { vm.selectProgram(it) },
                        onContinue = { f -> vm.openProgram(f) },
                        onMaxes = { vm.openMaxes(s.selected) },
                        onSkip = { vm.skipSession(s.program) },
                    ) { vm.openProgram(s.program.file) }
                }
                item(key = "tiles") {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Tile(
                            "Bodyweight",
                            s.bodyweight?.let { "${fmtNum(it.second)} kg" } ?: "Log it",
                            s.bodyweight?.let { it.first.pretty().replaceFirstChar(Char::uppercase) } ?: "Nothing logged yet",
                            Modifier.weight(1f),
                        ) { vm.askBodyweight = true }
                        Tile(
                            "History",
                            s.progress?.let { "${it.weekSets} sets" } ?: "Nothing yet",
                            if (s.progress != null) "Working sets this week" else "Logged sessions show here",
                            Modifier.weight(1f),
                        ) { vm.openHistory() }
                    }
                }
            }
        }
    }
}

/** Shows [SessionViewModel.notice] (backup done, …) once in [snackbar]. */
@Composable
internal fun NoticeEffect(vm: SessionViewModel, snackbar: SnackbarHostState) {
    LaunchedEffect(vm.notice) {
        val n = vm.notice ?: return@LaunchedEffect
        vm.noticeShown()
        snackbar.showSnackbar(n)
    }
}

/** A small outlined card: a label, a big value and a line under it. */
@Composable
private fun Tile(label: String, value: String, sub: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = outlinedCardColors(),
        border = BorderStroke(hairline, lineColor()),
        modifier = modifier.fillMaxHeight(),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

@Composable
private fun ProgramItem(
    c: ProgramCard, all: List<ProgramCard>,
    onSelect: (String) -> Unit, onContinue: (String) -> Unit, onMaxes: () -> Unit, onSkip: () -> Unit, onOpen: () -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    var confirmSkip by remember { mutableStateOf(false) }
    if (confirmSkip) {
        AlertDialog(
            onDismissRequest = { confirmSkip = false },
            title = { Text("Skip ${c.session}?") },
            text = { Text("Today's log gets only the header, marked #skipped. The program moves to the next session and no weights change.") },
            confirmButton = { Button(onClick = { confirmSkip = false; onSkip() }) { Text("Skip") } },
            dismissButton = { TextButton(onClick = { confirmSkip = false }) { Text("Cancel") } },
        )
    }
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(24.dp),
        colors = outlinedCardColors(),
        border = BorderStroke(hairline, if (c.inProgress) MaterialTheme.colorScheme.primary else lineColor()),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // the name picks another program when there is more than one
                Box(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (all.size > 1) Modifier.clip(RoundedCornerShape(8.dp)).clickable { picking = true } else Modifier,
                    ) {
                        Text(c.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (all.size > 1) Icon(Icons.Default.ArrowDropDown, "Pick a program", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                        all.forEach { p ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(p.name, fontWeight = if (p.file == c.file) FontWeight.SemiBold else FontWeight.Normal)
                                        Text(
                                            (if (p.inProgress) "In progress · " else "Next: ") + p.session,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                trailingIcon = { if (p.file == c.file) Icon(Icons.Default.Check, null) },
                                onClick = { picking = false; onSelect(p.file) },
                            )
                        }
                    }
                }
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
            Text(c.session, style = MaterialTheme.typography.headlineMedium)
            // the program has ended; its preamble names the next one
            c.continueWith?.let { (file, name) ->
                Text(
                    "This program is finished",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
                OutlinedButton(onClick = { onContinue(file) }, modifier = Modifier.fillMaxWidth(), border = BorderStroke(hairline, MaterialTheme.colorScheme.outline)) { Text("Continue with $name") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                // a session in progress is resumed or finished, not skipped
                if (!c.inProgress && c.continueWith == null) SmallAction("Skip session") { confirmSkip = true }
                SmallAction("Maxes", onMaxes)
            }
        }
    }
}

/** Outlined label; [color] tints text and outline (muted by default). */
@Composable
internal fun Pill(text: String, color: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    val c = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color
    val border = if (color == Color.Unspecified) lineColor() else c.copy(alpha = 0.6f)
    Surface(color = Color.Transparent, contentColor = c, shape = CircleShape, border = BorderStroke(hairline, border), modifier = modifier) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium)
    }
}

// ---- session --------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionScreen(vm: SessionViewModel, s: Screen.Session) {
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
    val pager = rememberPagerState(initialPage = if (vm.focusView) 0 else 1) { 2 }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { vm.showFocus(pager.currentPage == 0) }
    // Done on a set whose result matters asks what was done first; undoing never asks.
    // Holding Done (quick) logs the set as written, without asking, unless something is missing.
    var asking by remember { mutableStateOf<Step?>(null) }
    val tick: (Int, Int, Boolean) -> Unit = { line, set, quick ->
        val e = s.lines[line].sets[set]
        val p = s.next.lines[line]
        val complete = e.value.isNotBlank() && (!hasLoad(p) || e.load.isNotBlank())
        if (!e.done && asksResult(p) && !(quick && complete)) asking = Step(line, set) else vm.toggleDone(line, set)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { vm.home() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Home") } },
                    title = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(pos.session, fontWeight = FontWeight.SemiBold)
                                if (s.next.deload) {
                                    Spacer(Modifier.width(8.dp))
                                    Pill("Deload", MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            val start = vm.workoutStart
                            val clock = if (start != null) {
                                val now by produceState(System.currentTimeMillis(), start) { while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
                                " · " + clockText((now - start) / 1000)
                            } else ""
                            Text(
                                "${s.next.program.name} · meso ${pos.meso}, week ${pos.micro}$clock",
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
                                DropdownMenuItem(text = { Text("Switch to $name") }, onClick = { menu = false; vm.switchSession(name) })
                            }
                            if (s.sessions.size > 1) HorizontalDivider()
                            DropdownMenuItem(text = { Text("Clear entries and start over") }, onClick = { menu = false; vm.discardDraft() })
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
                SecondaryTabRow(
                    selectedTabIndex = pager.currentPage,
                    containerColor = MaterialTheme.colorScheme.background,
                    divider = { HorizontalDivider(thickness = hairline, color = lineColor()) },
                ) {
                    listOf("Focus", "All exercises").forEachIndexed { i, label ->
                        Tab(
                            selected = pager.currentPage == i,
                            onClick = { scope.launch { pager.animateScrollToPage(i) } },
                            text = { Text(label) },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        bottomBar = { BottomBar(vm, onFinish = { confirmFinish = true }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        HorizontalPager(pager, Modifier.fillMaxSize().padding(padding), beyondViewportPageCount = 1) { page ->
            if (page == 0) FocusPage(vm, s, tick) else ExerciseList(vm, s, tick)
        }
    }

    asking?.let { st ->
        // the sheet closes itself if the set went away (removed, session switched)
        if (s.lines.getOrNull(st.line)?.sets?.getOrNull(st.set) == null) asking = null
        else ResultSheet(vm, s, st, onClose = { asking = null })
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

// ---- asking what was done -------------------------------------------------------------------------

/**
 * Lines whose result decides what comes next: a load and a reps target (double progression, rep
 * stages, rest-pause, RPE). Their Done asks what was done. Timed, distance and unloaded lines
 * (mobility, cardio) are logged as written.
 */
private fun asksResult(p: PrescribedLine): Boolean {
    // max-rep sets have no number to pre-fill: always ask
    if (p.sets?.targets?.any { it is Target.Max || it is Target.OpenTimed } == true) return true
    // noask: a line not meant to progress is ticked as planned
    if (p.source.settings.noAsk) return false
    if (p.source.load == null) return false
    return when (p.sets?.targets?.firstOrNull()) {
        is Target.Reps, is Target.Stages, is Target.Myo, is Target.RpeTarget, is Target.Complex, is Target.Ladder -> true
        else -> false
    }
}

/** A field drawn as an outlined box, for the sheet where an empty field must still be visible. */
@Composable
private fun boxed() = Modifier.border(hairline, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 8.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultSheet(vm: SessionViewModel, s: Screen.Session, st: Step, onClose: () -> Unit) {
    val p = s.next.lines[st.line]
    val e = s.lines[st.line].sets[st.set]
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val withLoad = hasLoad(p)
    // a ladder rung's target is its planned reps
    val target = e.ladder?.let { n -> ladderOf(p, n)?.rungs?.getOrNull(e.rung ?: 0)?.let { n2 -> training.syntax.Target.Reps(n2) } } ?: p.sets?.targetFor(st.set)
    val typed = target is Target.Myo || target is Target.Complex // "13+5+3": typed, not picked
    val (lo, hi) = when (target) {
        is Target.Reps -> target.reps to target.reps
        is Target.Stages -> target.low to target.high
        else -> null to null
    }

    // weight: a number on the wheel, or text for loads like "bw+10"
    val plannedKg = e.load.toDoubleOrNull()
    val noPlan = withLoad && e.load.isBlank()
    val lastKg = (p.last?.line?.result?.loads?.firstOrNull() as? Load.Fixed)?.values?.firstOrNull()
    var kg by remember(st) { mutableStateOf(plannedKg ?: lastKg ?: 20.0) }
    var loadText by remember(st) { mutableStateOf(e.load) }
    val wheelLoad = withLoad && (plannedKg != null || noPlan)
    // max-rep sets start from the last result's best set
    val lastReps = p.last?.line?.result?.sets?.maxOfOrNull { (it as? SetResult.Reps)?.reps ?: 0 }?.takeIf { it > 0 }
    var reps by remember(st) { mutableStateOf(e.value.toIntOrNull() ?: lo ?: lastReps ?: 10) }
    var value by remember(st) { mutableStateOf(e.value) }

    val load = if (!withLoad) "" else if (wheelLoad) fmtNum(kg) else loadText.trim()
    val result = if (typed) value.trim() else "$reps"
    fun save() {
        vm.complete(st.line, st.set, load, result)
        scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                setLabel(p, s.lines[st.line], st.set) + "  ·  target " + (if (e.ladder != null) "${target?.let { describeTarget(it) }}" else targetText(p).substringAfter("× ")),
                style = MaterialTheme.typography.bodyMedium, color = muted,
            )

            if (withLoad) {
                Spacer(Modifier.height(20.dp))
                Text("Weight (kg)", style = MaterialTheme.typography.labelLarge, color = muted)
                if (noPlan) Text("No planned weight: set what you lifted", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.height(6.dp))
                if (wheelLoad) {
                    NumberWheel(kg, { kg = it }, step = p.jump ?: 2.5, max = maxOf(300.0, kg * 2))
                } else {
                    NumberField(loadText, { loadText = it }, "load", Modifier.fillMaxWidth().then(boxed()), large = true)
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(if (typed) "Reps (activation + mini-sets: 12+4+3)" else "Reps done", style = MaterialTheme.typography.labelLarge, color = muted)
            Spacer(Modifier.height(6.dp))
            if (typed) {
                NumberField(value, { value = it }, valueLabel(p), Modifier.fillMaxWidth().then(boxed()), large = true)
            } else {
                NumberWheel(reps.toDouble(), { reps = it.toInt() }, step = 1.0, max = maxOf(100.0, reps * 2.0), reachFrom = lo?.toDouble())
                if (lo != null) Text(
                    if (reps >= (hi ?: lo)) "Target hit" else if (reps >= lo) "In range" else "${lo - reps} short of the target",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (reps >= lo) MaterialTheme.colorScheme.primary else muted,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { save() },
                enabled = result.isNotBlank() && (!withLoad || load.isNotBlank()),
                modifier = Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(20.dp),
            ) {
                Icon(Icons.Default.Check, null)
                Spacer(Modifier.width(10.dp))
                val unit = if (load.firstOrNull()?.isDigit() == true) " kg" else ""
                Text("Save" + (if (withLoad) "  ·  $load$unit × $result" else "  ·  $result"), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/**
 * A horizontal number wheel: swipe left/right and it snaps to a value, − and + step it, a side number
 * scrolls to it on tap, and the centre number turns into a text field on tap for anything off the steps.
 * [reachFrom]: values from here up are tinted (reps that reach the target).
 */
@Composable
private fun NumberWheel(value: Double, onChange: (Double) -> Unit, step: Double, max: Double, reachFrom: Double? = null) {
    val items = remember(step, max, value) {
        val grid = (0..(max / step).toInt()).map { it * step }
        if (grid.any { kotlin.math.abs(it - value) < 1e-9 }) grid else (grid + value).sorted()
    }
    fun indexOf(v: Double) = items.indices.minByOrNull { kotlin.math.abs(items[it] - v) } ?: 0
    val state = rememberLazyListState(initialFirstVisibleItemIndex = indexOf(value))
    val center by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - mid) }?.index ?: state.firstVisibleItemIndex
        }
    }
    val haptic = LocalHapticFeedback.current
    // true while the wheel moves itself (to a typed or stepped value): numbers passed on the way aren't picks
    val auto = remember { object { var on = false } }
    suspend fun glideTo(i: Int) { auto.on = true; try { state.animateScrollToItem(i) } finally { auto.on = false } }
    val latestItems by rememberUpdatedState(items)
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onChange)
    // scrolling picks the value under the centre
    LaunchedEffect(state) {
        snapshotFlow { center }.collect { i ->
            val v = latestItems.getOrNull(i) ?: return@collect
            if (state.isScrollInProgress && !auto.on && kotlin.math.abs(v - latestValue) > 1e-9) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                latestOnChange(v)
            }
        }
    }
    // − / + / typing move the wheel to the value
    LaunchedEffect(value, items) {
        val i = indexOf(value)
        if (i != center) glideTo(i)
    }
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    val itemWidth = if (step % 1.0 != 0.0) 84.dp else 64.dp // room for "102.5"

    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedIconButton(onClick = { onChange((value - step).coerceAtLeast(0.0)) }, modifier = Modifier.padding(end = 6.dp).size(48.dp)) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        BoxWithConstraints(Modifier.weight(1f).height(64.dp), contentAlignment = Alignment.Center) {
            val side = (maxWidth - itemWidth) / 2
            // the centre slot
            Box(Modifier.width(itemWidth).fillMaxHeight().border(hairline, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), RoundedCornerShape(14.dp)))
            LazyRow(
                state = state,
                flingBehavior = rememberSnapFlingBehavior(state),
                contentPadding = PaddingValues(horizontal = side),
                // numbers fade out toward the ends instead of being cut off
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            Brush.horizontalGradient(0f to Color.Transparent, 0.3f to Color.Black, 0.7f to Color.Black, 1f to Color.Transparent),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                items(items.size) { i ->
                    val v = items[i]
                    val isCenter = i == center
                    val reach = reachFrom != null && v >= reachFrom
                    Box(
                        Modifier.width(itemWidth).fillMaxHeight().clickable {
                            if (isCenter) editing = true else { onChange(v); scope.launch { glideTo(i) } }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            fmtNum(v),
                            style = when {
                                !isCenter -> MaterialTheme.typography.titleMedium
                                fmtNum(v).length >= 5 -> MaterialTheme.typography.headlineSmall
                                else -> MaterialTheme.typography.headlineMedium
                            },
                            fontWeight = if (isCenter) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                isCenter -> MaterialTheme.colorScheme.onSurface
                                reach -> MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
            if (editing) {
                // typing over the wheel; Done or leaving the field keeps the number
                var text by remember { mutableStateOf(fmtNum(value)) }
                val focus = remember { FocusRequester() }
                fun commit() { text.replace(',', '.').toDoubleOrNull()?.let { onChange(it.coerceAtLeast(0.0)) }; editing = false }
                var focused by remember { mutableStateOf(false) }
                BasicTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit() }),
                    modifier = Modifier.width(itemWidth * 2).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp))
                        .border(hairline, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)).padding(vertical = 8.dp)
                        .focusRequester(focus)
                        .onFocusChanged { if (focused && !it.isFocused) commit(); focused = it.isFocused },
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        }
        OutlinedIconButton(onClick = { onChange(value + step) }, modifier = Modifier.padding(start = 6.dp).size(48.dp)) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

// ---- focus: one set at a time ----------------------------------------------------------------------

private fun hasLoad(p: PrescribedLine) = p.source.load != null && p.source.load !is Load.Rpe

/** "100 kg × 6 reps", "20 m", "0:45" — what a set holds right now. */
private fun stepText(s: Screen.Session, st: Step): String {
    val p = s.next.lines[st.line]
    val e = s.lines[st.line].sets[st.set]
    val load = if (hasLoad(p) && e.load.isNotBlank()) e.load + (if (e.load.first().isDigit()) " kg" else "") + "  ×  " else ""
    val unit = when (val u = valueLabel(p)) { "reps", "m" -> " $u"; else -> "" }
    return load + e.value + unit
}

@Composable
private fun FocusPage(vm: SessionViewModel, s: Screen.Session, tick: (Int, Int, Boolean) -> Unit) {
    val steps = focusSteps(s, vm.skipped)
    val cur = steps.firstOrNull()
    if (cur == null) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
            }
            Spacer(Modifier.height(16.dp))
            Text("All sets done", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Check the list if you want to change anything, then Finish to save.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
            )
            vm.lastDone?.let { UndoButton(vm, it) }
        }
        return
    }
    val p = s.next.lines[cur.line]
    val l = s.lines[cur.line]
    val e = l.sets[cur.set]
    val bs = blocks(s.next)
    val block = bs.first { cur.line in it }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
        // where we are
        val where = if (block.count() > 1) {
            "Superset ${p.source.group} · " + block.joinToString(" + ") { s.next.lines[it].name }
        } else "Exercise ${bs.indexOf(block) + 1} of ${bs.size}"
        Text(where, style = MaterialTheme.typography.labelLarge, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Text(p.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            setLabel(p, l, cur.set),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
        )
        // a plain weight is already in the kg field below
        val weight = weightText(p)?.takeUnless { p.load is ResolvedLoad.Value && p.source.load !is Load.Bodyweight }
        val jump = p.load is ResolvedLoad.Value && p.progressed && p.jump != null
        if (weight != null || jump || p.miniRest != null) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                weight?.let { Pill(it, MaterialTheme.colorScheme.primary) }
                if (jump) Pill("+${fmtNum(p.jump!!)} kg", MaterialTheme.colorScheme.tertiary)
                p.miniRest?.let { Pill("Mini-sets ${durationText(it.seconds.toDouble())}") }
            }
        }
        p.last?.line?.result?.let { r ->
            Text(
                "Last ${p.last!!.date.pretty()}:  ${resultText(r)}" + if (p.last!!.counted) "" else " (start here)",
                style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 8.dp),
            )
        }

        // the set
        Spacer(Modifier.height(24.dp))
        val shape = RoundedCornerShape(20.dp)
        Row(
            Modifier.fillMaxWidth().border(hairline, lineColor(), shape).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasLoad(p)) {
                NumberField(e.load, { vm.editSet(cur.line, cur.set, load = it) }, "kg", Modifier.weight(1f), large = true)
                Text("×", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.headlineSmall, color = muted)
            }
            NumberField(e.value, { vm.editSet(cur.line, cur.set, value = it) }, valueLabel(p), Modifier.weight(1f), large = true)
        }
        l.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }

        Spacer(Modifier.height(16.dp))
        val round = e.round(cur.set)
        val partner = block.firstOrNull { j -> j > cur.line && s.lines[j].sets.withIndex().any { (k, x) -> x.round(k) == round && !x.done } }
        val every = p.source.settings.every
        val rungLeft = e.ladder != null && l.sets.withIndex().any { (k, x) -> k != cur.set && x.ladder == e.ladder && !x.done }
        val after = when {
            every != null -> "next set on the clock"
            rungLeft -> ladderOf(p, e.ladder!!)?.restAfter(e.rung ?: 0)?.takeIf { it > 0 }?.let { "rest ${durationText(it.toDouble())}" } ?: "next rung"
            partner != null -> innerRest(p)?.let { "rest ${durationText(it.seconds.toDouble())}, then ${s.next.lines[partner].name}" }
                ?: "then ${s.next.lines[partner].name}"
            p.rest.seconds > 0 -> "rest ${durationText(p.rest.seconds.toDouble())}"
            else -> null
        }
        val open = p.sets?.targets?.let { it.getOrNull(cur.set) ?: it.lastOrNull() } is Target.OpenTimed
        val sw = vm.stopwatch
        if (open) Button(
            // an open-ended timed set (`1x?min`): Start runs a stopwatch, Stop logs its time
            onClick = { if (sw != null) vm.stopStopwatch() else vm.startStopwatch(cur.line, cur.set) },
            modifier = Modifier.fillMaxWidth().height(64.dp),
            shape = RoundedCornerShape(20.dp),
        ) {
            Icon(if (sw != null) Icons.Default.Check else Icons.Default.PlayArrow, null)
            Spacer(Modifier.width(10.dp))
            if (sw != null) {
                val now by produceState(System.currentTimeMillis(), sw) { while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(500) } }
                Text("Stop  ·  " + clockText((now - sw.start) / 1000), style = MaterialTheme.typography.titleMedium)
            } else Text("Start", style = MaterialTheme.typography.titleMedium)
        } else HoldButton(
            onClick = { tick(cur.line, cur.set, false) },
            onHold = { tick(cur.line, cur.set, true) },
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) {
            // a timed set with the timer on: Done starts the set's countdown
            val timed = vm.timedSets && p.sets?.targets?.let { it.getOrNull(cur.set) ?: it.lastOrNull() } is Target.Timed
            Icon(if (timed) Icons.Default.PlayArrow else Icons.Default.Check, null)
            Spacer(Modifier.width(10.dp))
            Text((if (timed) "Start ${e.value}" else "Done") + (after?.let { "  ·  $it" } ?: ""), style = MaterialTheme.typography.titleMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            vm.lastDone?.let { UndoButton(vm, it) }
            Spacer(Modifier.weight(1f))
            p.miniRest?.let { r -> SmallAction("Mini-set rest ${durationText(r.seconds.toDouble())}") { vm.startTimer(r.seconds.toLong(), "Mini-set: ${p.name}") } }
            // only worth offering when something else is left to do first
            if (steps.any { st -> st.line !in block }) {
                SmallAction(if (block.count() > 1) "Skip superset" else "Skip for now") { vm.skip(cur.line) }
            }
        }

        // what comes next
        val next = steps.getOrNull(1)
        if (next != null) {
            Spacer(Modifier.height(20.dp))
            HorizontalDivider(thickness = hairline, color = lineColor())
            Spacer(Modifier.height(16.dp))
            Text("NEXT", style = MaterialTheme.typography.labelMedium, color = muted)
            Spacer(Modifier.height(4.dp))
            val np = s.next.lines[next.line]
            Text(np.name, style = MaterialTheme.typography.titleLarge)
            Text(
                setLabel(np, s.lines[next.line], next.set) + "  ·  ${stepText(s, next)}",
                style = MaterialTheme.typography.bodyMedium, color = muted,
            )
            // straight sets: also say which exercise follows them (in a superset, NEXT already names the partner)
            val nextOther = steps.firstOrNull { st -> bs.first { st.line in it } != block }
            if (block.count() == 1 && bs.first { next.line in it } == block && nextOther != null) {
                Text(
                    "After that: ${s.next.lines[nextOther.line].name}",
                    style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun UndoButton(vm: SessionViewModel, st: Step) {
    SmallAction("Undo last set") { vm.toggleDone(st.line, st.set) }
}

@Composable
private fun ExerciseList(vm: SessionViewModel, s: Screen.Session, tick: (Int, Int, Boolean) -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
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
        itemsIndexed(s.next.lines) { i, p -> LineCard(vm, s, i, p, s.lines[i], tick) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineCard(vm: SessionViewModel, s: Screen.Session, i: Int, p: PrescribedLine, l: LineState, tick: (Int, Int, Boolean) -> Unit) {
    val allDone = l.sets.isNotEmpty() && l.sets.all { it.done }
    var lineMenu by remember { mutableStateOf(false) }
    var noteOpen by remember { mutableStateOf(l.note.isNotEmpty()) }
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
                Box {
                    IconButton(onClick = { lineMenu = true }, Modifier.size(36.dp)) {
                        Icon(Icons.Default.MoreVert, "Exercise menu", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = lineMenu, onDismissRequest = { lineMenu = false }) {
                        val ladder = l.sets.lastOrNull()?.ladder
                        DropdownMenuItem(text = { Text(if (ladder != null) "Add a ladder" else "Add a set") }, onClick = { lineMenu = false; vm.addSet(i) })
                        if (if (ladder != null) ladder > 0 else l.sets.size > 1) DropdownMenuItem(
                            text = { Text(if (ladder != null) "Remove last ladder" else "Remove last set") },
                            onClick = { lineMenu = false; vm.removeSet(i) },
                        )
                        DropdownMenuItem(
                            text = { Text(if (noteOpen) "Hide note" else if (l.note.isEmpty()) "Add note" else "Show note") },
                            onClick = { lineMenu = false; noteOpen = !noteOpen },
                        )
                    }
                }
            }

            // what to lift, rest, tempo
            val load = p.load
            val weight = weightText(p)
            // in a superset the round's rest comes after its last line; the others go straight on
            // unless they have their own r (rest before the next exercise)
            val block = blocks(s.next).first { i in it }
            val chips = listOfNotNull(
                p.source.settings.every?.let { "Every ${durationText(it.seconds.toDouble())}" }
                    ?: (if (i != block.last) (innerRest(p)?.let { "Rest ${durationText(it.seconds.toDouble())}, then " } ?: "Then ") + s.next.lines[i + 1].name else null)
                    ?: p.rest.seconds.takeIf { it > 0 }?.let { "Rest ${durationText(it.toDouble())}" },
                p.miniRest?.let { "Mini-sets ${durationText(it.seconds.toDouble())}" },
                ladderOf(p, 0)?.let { t -> ladderRestText(t) },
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
                        "Last ${last.date.pretty()}:  ${resultText(r)}" + if (last.counted) "" else " (start here)",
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
            val ladders = l.sets.mapNotNull { it.ladder }.distinct().size
            l.sets.forEachIndexed { j, e ->
                // more than one ladder: a small heading above each
                if (ladders > 1 && e.rung == 0) Text(
                    "Ladder ${(e.ladder ?: 0) + 1}", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = if (j > 0) 6.dp else 0.dp, bottom = 4.dp),
                )
                SetRow(
                    number = (e.rung ?: j) + 1, entry = e, hasLoad = hasLoad, valueLabel = valueLabel(p),
                    onLoad = { vm.editSet(i, j, load = it) },
                    onValue = { vm.editSet(i, j, value = it) },
                    onToggle = { tick(i, j, false) },
                    onHold = { tick(i, j, true) },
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

            p.miniRest?.let { r ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    SmallAction("Mini-set rest ${durationText(r.seconds.toDouble())}") { vm.startTimer(r.seconds.toLong(), "Mini-set: ${p.name}") }
                }
            }
            if (noteOpen) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = l.note, onValueChange = { vm.setNote(i, it) }, placeholder = { Text("Note") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                )
            }
        }
    }
}

/** "Rungs: rest 30 s → 5 s", "Rungs: rest 20 s", "Rungs: straight on". */
private fun ladderRestText(t: Target.Ladder): String {
    val from = t.restFrom ?: return "Rungs: straight on"
    val to = t.restTo
    return "Rungs: rest ${durationText(from.seconds)}" + (to?.let { " → ${durationText(it.seconds)}" } ?: "")
}

/** A filled button like [Button] that also takes a long press: tap = [onClick], hold = [onHold]. */
@Composable
private fun HoldButton(onClick: () -> Unit, onHold: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val haptic = LocalHapticFeedback.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier.clip(RoundedCornerShape(20.dp)).combinedClickable(
            onClickLabel = "Done", onLongClickLabel = "Done as written",
            onClick = onClick,
            onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onHold() },
        ),
    ) {
        Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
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
    onHold: () -> Unit,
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
        // tap: done (asks what was done where it matters); hold: done as written
        val haptic = LocalHapticFeedback.current
        Box(
            Modifier.padding(4.dp).size(40.dp).clip(CircleShape)
                .then(
                    if (entry.done) Modifier.background(MaterialTheme.colorScheme.primary)
                    else Modifier.border(hairline, MaterialTheme.colorScheme.outline, CircleShape),
                )
                .combinedClickable(
                    onClickLabel = "Done", onLongClickLabel = "Done as written",
                    onClick = onToggle,
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onHold() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Check, "Done",
                tint = if (entry.done) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Borderless field: the value large, its unit small underneath. */
@Composable
private fun NumberField(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    large: Boolean = false, focus: FocusRequester? = null,
) {
    val numeric = label in setOf("kg", "reps", "m", "other number") && value.none { it.isLetter() }
    val plus = label.startsWith("reps a+") // rest-pause and complexes: digits and "+"
    Column(modifier) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = (if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleMedium).copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = if (plus) KeyboardType.Phone else if (numeric) KeyboardType.Decimal else KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
        )
        Text(label, style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
