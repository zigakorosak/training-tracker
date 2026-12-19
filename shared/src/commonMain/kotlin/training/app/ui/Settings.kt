package training.app.ui

import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import training.app.SessionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(vm: SessionViewModel, onPickFolder: () -> Unit, onPickBackupFolder: () -> Unit) {
    BackHandler { vm.home() }
    val platform = vm.platform
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    NoticeEffect(vm, snackbar)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = { vm.home() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            item {
                Section("Data folder")
                Text(vm.folder?.let { platform.files(it).description } ?: "None picked", style = MaterialTheme.typography.bodyLarge)
                Note("The folder with programs, logs and body. The app reads and writes these files directly.")
                OutlinedButton(onClick = onPickFolder, modifier = Modifier.padding(top = 8.dp)) { Text("Change folder") }
                Divider()

                val backups = platform.backups
                if (backups != null) {
                Section("Backup")
                Text(
                    "Zips the whole data folder into one file, named by date. Syncthing's old versions (.stversions) are left out.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                Text("Saved to", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(vm.backupFolder + if (vm.backupIsDefault) " (Download)" else "", style = MaterialTheme.typography.bodyLarge)
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onPickBackupFolder) { Text("Change") }
                    if (!vm.backupIsDefault) TextButton(onClick = { vm.backupFolderPicked(null) }) { Text("Use Download") }
                }
                Button(onClick = { vm.backup() }, enabled = !vm.backingUp, modifier = Modifier.fillMaxWidth()) {
                    Text(if (vm.backingUp) "Backing up…" else "Back up now")
                }
                Note(
                    if (vm.lastBackup == 0L) "No backup made yet."
                    else "Last backup " + agoText(platform.nowMillis() - vm.lastBackup) + ".",
                )
                Divider()
                }

                Section("Timed sets")
                Row(
                    Modifier.fillMaxWidth().clickable { vm.toggleTimedSets(!vm.timedSets) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Done on a set for time (2x15s) starts a countdown for the set, then the rest.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = vm.timedSets, onCheckedChange = null)
                }
                Divider()

                val overlay = platform.overlay
                if (overlay != null) {
                Section("Floating rest timer")
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val on = !vm.bubble
                        vm.toggleBubble(on)
                        // drawing over other apps needs a permission granted in system settings
                        if (on && !overlay.canDraw()) overlay.requestPermission()
                    }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "While you rest with Training in the background, a round countdown floats over other apps. " +
                            "Flick it to either side; drag it onto the X to hide it until the next rest.",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = vm.bubble, onCheckedChange = null)
                }
                if (vm.bubble && !overlay.canDraw()) Note("Needs permission to draw over other apps: tap the switch again to grant it.")
                Divider()
                }

                if (platform.hasWidgets) {
                Section("Widgets")
                Text(
                    "Four widgets: Next session, Volume, Bodyweight and an Overview of all three. " +
                        "Long-press a widget and open its settings to turn its background on or off and set how see-through it is.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Divider()
                }

                Section("App")
                Text("Version ${platform.versionName}", style = MaterialTheme.typography.bodyLarge)
                val updater = platform.updater
                if (updater != null) OutlinedButton(
                    onClick = {
                        scope.launch {
                            val v = updater.check(force = true)
                            snackbar.showSnackbar(if (v != null) "Version $v is available" else "The app is up to date")
                        }
                    },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text("Check for updates") }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Divider() {
    HorizontalDivider(thickness = hairline, color = lineColor(), modifier = Modifier.padding(top = 16.dp))
}

/** "5 minutes ago", "3 hours ago", "2 days ago". */
internal fun agoText(ms: Long): String {
    val min = ms / 60_000
    fun n(v: Long, unit: String) = "$v $unit" + (if (v == 1L) "" else "s") + " ago"
    return when {
        min < 1 -> "just now"
        min < 60 -> n(min, "minute")
        min < 60 * 24 -> n(min / 60, "hour")
        else -> n(min / (60 * 24), "day")
    }
}
