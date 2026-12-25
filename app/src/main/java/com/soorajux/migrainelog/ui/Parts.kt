package com.soorajux.migrainelog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/* Small building blocks shared by the screens. */

private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM")
fun LocalDate.pretty(): String = format(LONG_DAY)

@Composable
fun clockText(minutes: Int): String {
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    return LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a"))
}

/** A form page: title, scrolling content, one main button that stays in reach of the thumb. */
@Composable
fun FormPage(
    title: String, onBack: () -> Unit, saveText: String = "Save", canSave: Boolean = true,
    hint: String? = null, onSave: () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(bottomBar = {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxWidth().padding(20.dp, 10.dp, 20.dp, 24.dp)) {
                if (!canSave && hint != null) Text(hint, Modifier.padding(bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onBack, Modifier.heightIn(min = 52.dp)) { Text("Cancel") }
                    Button(onSave, Modifier.weight(1f).heightIn(min = 52.dp), enabled = canSave) { Text(saveText) }
                }
            }
        }
    }) { inner -> Page(inner) { PageTitle(title); content() } }
}

@Composable
fun Page(inner: PaddingValues, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(20.dp, 16.dp),
    verticalArrangement = Arrangement.spacedBy(20.dp), content = content,
)

@Composable
fun PageTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier,
    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Question(text: String, help: String? = null, content: @Composable () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        if (help != null) Quiet(help)
        content()
    }

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Surface(
    modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** Pick one. Nothing is chosen to begin with, so the app never nudges the answer. Tap again to clear. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> PickOne(options: List<Pair<T, String>>, chosen: T?, name: String, onPick: (T?) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) FilterChip(
            selected = value == chosen, onClick = { onPick(if (value == chosen) null else value) },
            label = { Text(label, Modifier.padding(vertical = 10.dp).widthIn(min = 18.dp), textAlign = TextAlign.Center) },
            modifier = Modifier.widthIn(min = 48.dp).semantics { contentDescription = "$name: $label" })
    }

@Composable
fun Scale(from: Int, to: Int, low: String, high: String, chosen: Int?, name: String, onPick: (Int?) -> Unit) = Column {
    PickOne((from..to).map { it to "$it" }, chosen, name, onPick)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Quiet("$from = $low"); Quiet("$to = $high") }
}

@Composable
fun YesNo(chosen: Boolean?, name: String, onPick: (Boolean?) -> Unit) =
    PickOne(listOf(true to "Yes", false to "No"), chosen, name, onPick)

/** Starts empty ("Not answered"); the first tap on + gives 0, so 0 is a real answer. */
@Composable
fun Stepper(value: Int?, name: String, max: Int = 30, onChange: (Int?) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, Modifier.weight(1f))
        OutlinedButton({ onChange(if (value == null || value == 0) null else value - 1) },
            Modifier.semantics { contentDescription = "Less: $name" }, enabled = value != null) { Text("−") }
        Text(value?.toString() ?: "–", Modifier.widthIn(min = 24.dp), style = MaterialTheme.typography.titleMedium)
        OutlinedButton({ onChange(if (value == null) 0 else minOf(value + 1, max)) },
            Modifier.semantics { contentDescription = "More: $name" }) { Text("+") }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeButton(minutes: Int?, emptyText: String, startAt: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.heightIn(min = 48.dp)) { Text(minutes?.let { clockText(it) } ?: emptyText) }
    if (open) {
        val start = minutes ?: startAt
        val state = rememberTimePickerState(start / 60, start % 60,
            android.text.format.DateFormat.is24HourFormat(LocalContext.current))
        AlertDialog(onDismissRequest = { open = false }, text = { TimePicker(state) },
            confirmButton = { TextButton({ onPick(state.hour * 60 + state.minute); open = false }) { Text("Set time") } },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateButton(day: LocalDate, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.heightIn(min = 48.dp)) {
        Text(day.format(DateTimeFormatter.ofPattern("EEE d MMM")))
    }
    if (open) {
        val state = rememberDatePickerState(day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(onDismissRequest = { open = false }, confirmButton = {
            TextButton({
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()) }
                open = false
            }) { Text("Set date") }
        }, dismissButton = { TextButton({ open = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}
