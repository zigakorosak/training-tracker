package training.app

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import training.syntax.BodySeries
import training.syntax.Workspace
import training.syntax.bodySeries
import java.io.File
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import training.app.ui.AppTheme
import kotlin.math.roundToInt

/**
 * A widget's settings: background on or off, how opaque it is, and for a body chart which measurements. Opens when a widget is placed and,
 * from Android 12, from the widget's long-press menu. Changes show on the widget straight away.
 */
class WidgetSettingsActivity : ComponentActivity() {
    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        // leaving without Done still keeps the widget, with the settings it has
        setResult(RESULT_OK, result)
        val prefs = Prefs(this)
        // only the widgets with a body chart pick measurements
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className
        val hasBody = provider == BodyweightWidget::class.java.name || provider == OverviewWidget::class.java.name
        enableEdgeToEdge()
        setContent {
            AppTheme(dynamic = { dynamicColors(this, it) }) {
                var background by remember { mutableStateOf(prefs.widgetBackground(id)) }
                var opacity by remember { mutableIntStateOf(prefs.widgetOpacity(id)) }
                val body = remember { mutableStateListOf<String>().apply { addAll(prefs.widgetBody(id)) } }
                var measurements by remember { mutableStateOf<List<BodySeries>>(emptyList()) }
                if (hasBody) LaunchedEffect(Unit) {
                    measurements = withContext(Dispatchers.IO) {
                        runCatching { bodySeries(Workspace.load(dataFolder(prefs.folder!!).readAll())) }.getOrDefault(emptyList())
                    }
                }
                fun apply() { prefs.setWidget(id, background, opacity); prefs.setWidgetBody(id, body); BaseWidget.refreshAll(this) }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("Widget", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Preview(background, opacity)
                        Row(
                            Modifier.fillMaxWidth().clickable { background = !background; apply() },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Background", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (background) "A black card behind the text" else "Text straight on the wallpaper",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = background, onCheckedChange = null)
                        }
                        Column {
                            Text("Opacity: $opacity%", style = MaterialTheme.typography.titleMedium, color = if (background) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = opacity.toFloat(),
                                onValueChange = { opacity = (it / 5).roundToInt() * 5 },
                                onValueChangeFinished = { apply() },
                                valueRange = 10f..100f,
                                enabled = background,
                            )
                        }
                        if (hasBody && measurements.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Body chart", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Up to three measurements on one chart, each line in its own colour.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (s in measurements) {
                                    val on = s.name in body
                                    FilterChip(
                                        selected = on,
                                        enabled = on || body.size < 3,
                                        onClick = {
                                            if (on) { if (body.size > 1) body.remove(s.name) } else body.add(s.name)
                                            apply()
                                        },
                                        label = { Text(s.label) },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { background = true; opacity = 100; apply() }) { Text("Reset") }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { apply(); setResult(RESULT_OK, result); finish() }) { Text("Done") }
                        }
                    }
                }
            }
        }
    }
}

/** The widget's card over a stand-in wallpaper, to see the opacity. */
@androidx.compose.runtime.Composable
private fun Preview(background: Boolean, opacity: Int) {
    Box(
        Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF5B7DB1), Color(0xFFC77D5E), Color(0xFFE8D9A8)))),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxWidth(0.8f).height(84.dp).clip(RoundedCornerShape(20.dp))
                .background(if (background) Color.Black.copy(alpha = opacity / 100f) else Color.Transparent)
                .padding(16.dp),
        ) {
            Column {
                Text("PROGRAM", color = Color(0xFFB4C5FF), style = MaterialTheme.typography.labelSmall)
                Text("Next session", color = Color.White, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}
