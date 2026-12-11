package training.app.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import training.app.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import training.app.LineState
import training.app.RestTimerService
import training.app.Screen
import training.app.SessionViewModel
import training.app.Updater
import kotlinx.coroutines.launch
import training.syntax.*

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val colors = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun App(vm: SessionViewModel, onPickFolder: () -> Unit, onGrantFiles: () -> Unit) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val update by Updater.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { Updater.check(context) }
    Surface(Modifier.fillMaxSize()) {
      Column(Modifier.fillMaxSize()) {
        update?.let { UpdateBanner(it, Modifier.windowInsetsPadding(WindowInsets.statusBars)) }
        // the banner takes the status bar space; the screen below must not pad for it again
        Box(Modifier.weight(1f).then(if (update != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
        when (val s = screen) {
            Screen.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            Screen.NeedPermission -> Message(
                "The app reads and writes your training folder directly (logs/, programs/, body/), " +
                    "so it needs access to all files.",
                "Grant access", onGrantFiles,
            )
            Screen.PickFolder -> Message(
                "Pick your training folder: the one with logs/, programs/ and body/ inside, e.g. a Syncthing folder.",
                "Pick folder", onPickFolder,
            )
            is Screen.Problem -> Message(s.message, "Pick another folder", onPickFolder)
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
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val text = when (state) {
                is Updater.State.Available -> "Version ${state.version} is available"
                is Updater.State.Downloading -> "Downloading ${state.version}… ${state.percent}%"
                is Updater.State.Installing -> "Installing ${state.version}…"
                is Updater.State.Failed -> "Update failed: ${state.message}"
            }
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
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
    }
}

@Composable
private fun Message(text: String, button: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onClick) { Text(button) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionScreen(vm: SessionViewModel, s: Screen.Session, onPickFolder: () -> Unit) {
    // the screen stays on while a session is open
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var menu by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    val pos = s.next.position
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(pos.session + if (s.next.deload) " · deload" else "")
                        Text(
                            "${s.next.program.name} · ${s.next.date} · meso ${pos.meso}.${pos.micro}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        s.sessions.forEach { name ->
                            DropdownMenuItem(text = { Text("Switch to $name") }, onClick = { menu = false; vm.switchSession(name) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Start over (discard entries)") }, onClick = { menu = false; vm.discardDraft() })
                        DropdownMenuItem(text = { Text("Reload files") }, onClick = { menu = false; vm.load() })
                        DropdownMenuItem(text = { Text("Pick another folder") }, onClick = { menu = false; onPickFolder() })
                    }
                },
            )
        },
        bottomBar = { BottomBar(vm, onFinish = { confirmFinish = true }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val notes = s.next.notes + s.diagnostics.filter { it.severity == Severity.ERROR }.take(3).map { it.toString() }
            if (notes.isNotEmpty()) item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Column(Modifier.padding(12.dp)) { notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } }
                }
            }
            itemsIndexed(s.next.lines) { i, p -> LineCard(vm, s, i, p, s.lines[i]) }
        }
    }

    if (confirmFinish) {
        val done = s.lines.count { l -> l.sets.any { it.done } }
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish session?") },
            text = { Text("$done of ${s.lines.size} exercises have sets done. The log is written to logs/${s.next.date}.md.") },
            confirmButton = { TextButton(onClick = { confirmFinish = false; vm.finish() }) { Text("Save log") } },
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
    BottomAppBar {
        val t = timer
        if (t != null) {
            val left = ((t.endsAt - now) / 1000).coerceAtLeast(0)
            Icon(painterResource(R.drawable.ic_timer), null, Modifier.padding(start = 12.dp))
            Text(
                "%d:%02d".format(left / 60, left % 60),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            TextButton(onClick = { vm.startTimer((t.endsAt - now) / 1000 + 30, t.label) }) { Text("+30s") }
            TextButton(onClick = { vm.stopTimer() }) { Text("Stop") }
        } else {
            Text("No rest running", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = onFinish, modifier = Modifier.padding(end = 12.dp)) { Text("Finish") }
    }
}

private fun describeSets(p: PrescribedLine): String {
    val s = p.sets ?: return ""
    val count = s.count?.toString() ?: "?"
    val targets = s.targets.joinToString(",") { t ->
        when (t) {
            is Target.Reps -> t.reps.toString() + (t.rpeCap?.let { "@rpe${fmtNum(it)}" } ?: "")
            is Target.Stages -> "${t.low}-${t.high}"
            is Target.Complex -> t.parts.joinToString("+")
            is Target.Timed -> fmtDuration(Duration(t.seconds))
            is Target.Distance -> "${fmtNum(t.metres)}m"
            is Target.RpeTarget -> "rpe${fmtNum(t.rpe)}"
            is Target.Myo -> "myo${t.target}"
        }
    }
    return "${count}×$targets"
}

@Composable
private fun LineCard(vm: SessionViewModel, s: Screen.Session, i: Int, p: PrescribedLine, l: LineState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                p.source.group?.let { Text("$it.", Modifier.padding(end = 6.dp), fontWeight = FontWeight.Bold) }
                Text(p.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(describeSets(p), style = MaterialTheme.typography.titleSmall)
            }
            val how = when (val load = p.load) {
                is ResolvedLoad.Value -> "@" + load.kg.joinToString(",") { fmtNum(it) } + " · " + load.how
                is ResolvedLoad.Choose -> "@? · " + load.why
                null -> null
            }
            val details = listOfNotNull(
                how,
                p.source.settings.every?.let { "every ${fmtDuration(it)}" } ?: "rest ${fmtDuration(p.rest)}",
                p.miniRest?.let { "mini-sets ${fmtDuration(it)}" },
                p.stage?.let { "stage $it" },
                p.source.settings.tempo?.let { "tempo $it" },
            ).joinToString(" · ")
            Text(details, style = MaterialTheme.typography.bodySmall)
            p.last?.let { last ->
                Text(
                    "Last ${last.date}: " + last.line.raw.substringAfter('[', "").substringBefore(']'),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (p.alternatives.isNotEmpty()) {
                Text("Or: " + p.alternatives.joinToString(" | ") { it.name }, style = MaterialTheme.typography.bodySmall)
            }
            p.source.comment?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

            Spacer(Modifier.height(8.dp))
            l.sets.forEachIndexed { j, e ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${j + 1}", Modifier.width(20.dp))
                    if (p.source.load != null) {
                        OutlinedTextField(
                            value = e.load, onValueChange = { vm.editSet(i, j, load = it) },
                            label = { Text("kg") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        )
                    }
                    OutlinedTextField(
                        value = e.value, onValueChange = { vm.editSet(i, j, value = it) },
                        label = { Text(if (p.miniRest != null) "reps a+b+c" else "done") }, singleLine = true,
                        modifier = Modifier.weight(1.3f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    )
                    FilledIconToggleButton(checked = e.done, onCheckedChange = { vm.toggleDone(i, j) }) {
                        Icon(Icons.Default.Check, "Done")
                    }
                }
            }
            l.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.removeSet(i) }) { Text("− set") }
                TextButton(onClick = { vm.addSet(i) }) { Text("+ set") }
                Spacer(Modifier.weight(1f))
                p.miniRest?.let { TextButton(onClick = { vm.startTimer(it.seconds.toLong(), "Mini-set: ${p.name}") }) { Text("Mini ${fmtDuration(it)}") } }
                if (p.rest.seconds > 0) TextButton(onClick = { vm.startTimer(p.rest.seconds.toLong(), "Rest after ${p.name}") }) { Text("Rest ${fmtDuration(p.rest)}") }
            }

            // double progression: when every set hit its target, ask increase or hold (spec: Progression)
            if (vm.allTargetsHit(s, i)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("All targets hit:", style = MaterialTheme.typography.bodyMedium)
                    FilterChip(selected = !l.hold, onClick = { vm.setHold(i, false) }, label = { Text("Increase next time") })
                    FilterChip(selected = l.hold, onClick = { vm.setHold(i, true) }, label = { Text("Hold") })
                }
            }
            var noteOpen by remember { mutableStateOf(l.note.isNotEmpty()) }
            if (noteOpen) {
                OutlinedTextField(
                    value = l.note, onValueChange = { vm.setNote(i, it) }, label = { Text("Note") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            } else {
                TextButton(onClick = { noteOpen = true }) { Text("Add note") }
            }
        }
    }
}
