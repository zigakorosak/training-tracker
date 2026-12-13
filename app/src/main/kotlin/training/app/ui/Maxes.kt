package training.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import training.app.Screen
import training.app.SessionViewModel
import training.syntax.MaxInfo
import training.syntax.fmtNum

// Maxes of a program. Numbers only: the best estimated 1RM is shown next to each max, and nothing
// suggests raising or lowering one. A change is a `!max` line in today's log.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MaxesScreen(vm: SessionViewModel, s: Screen.Maxes) {
    BackHandler { vm.home() }
    var editing by remember { mutableStateOf<MaxInfo?>(null) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Maxes", fontWeight = FontWeight.SemiBold)
                        Text(s.programName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = { vm.home() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (s.maxes.isEmpty()) item {
                Text(
                    "This program loads nothing by percentage and no max is logged.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(s.maxes, key = { it.name.lowercase() }) { m ->
                Card(
                    onClick = { if (!m.fromProgram) editing = m },
                    enabled = !m.fromProgram,
                    shape = RoundedCornerShape(16.dp),
                    colors = outlinedCardColors(),
                    border = BorderStroke(hairline, lineColor()),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name, fontWeight = FontWeight.SemiBold)
                            val sub = buildList {
                                m.tm?.let { add("training max ${fmtNum(it)}%") }
                                s.recentBest[m.name]?.let { add("best e1RM 8 weeks ${fmtNum(Math.round(it).toDouble())} kg") }
                                if (m.fromProgram) add("set in the program file")
                            }
                            if (sub.isNotEmpty()) Text(
                                sub.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            m.max?.let { "${fmtNum(it)} kg" } ?: "No max",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (m.max == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            item {
                Text(
                    "Tap a max to change it; the change is written as a !max line in today's log and applies from today. " +
                        "Maxes set in the program file win over logged ones for that program, so change those in the file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
    editing?.let { m -> MaxDialog(m, onDismiss = { editing = null }) { max, tm -> editing = null; vm.setMax(m.name, max, tm) } }
}

@Composable
private fun MaxDialog(m: MaxInfo, onDismiss: () -> Unit, onSave: (Double, Double?) -> Unit) {
    var max by remember { mutableStateOf(m.max?.let { fmtNum(it) } ?: "") }
    var tm by remember { mutableStateOf(m.tm?.let { fmtNum(it) } ?: "") }
    val maxValue = max.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val tmValue = tm.replace(',', '.').toDoubleOrNull()
    val tmOk = tm.isBlank() || (tmValue != null && tmValue in 1.0..120.0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(m.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = max, onValueChange = { max = it }, label = { Text("Max (kg)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = tm, onValueChange = { tm = it }, label = { Text("Training max % (optional)") }, singleLine = true,
                    isError = !tmOk,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = { Button(onClick = { onSave(maxValue!!, tmValue) }, enabled = maxValue != null && tmOk) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Today's bodyweight, added to body/bw-YYYY.md. */
@Composable
internal fun BodyweightDialog(latest: Double?, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf(latest?.let { fmtNum(it) } ?: "") }
    val value = text.replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..400.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bodyweight today") },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text("kg") }, singleLine = true,
                supportingText = latest?.let { { Text("Last logged: ${fmtNum(it)} kg") } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { Button(onClick = { onSave(value!!) }, enabled = value != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
