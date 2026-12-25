package com.soorajux.migrainelog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
val SHORT_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
fun LocalDate.pretty(): String = format(LONG_DAY)

@Composable
fun clockText(minutes: Int): String {
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    return LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a"))
}

private val WIDEST = 560.dp                       // on a tablet, lines stay short enough to read
private val ROUND = RoundedCornerShape(14.dp)     // things you press
private val CELL = RoundedCornerShape(10.dp)      // answers

// ---------- pages ----------

@Composable
fun Page(inner: PaddingValues, content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = WIDEST).fillMaxWidth().padding(20.dp, 20.dp, 20.dp, 28.dp), content = content)
    }

/** A form: title, scrolling questions, and one main button that stays in reach of the thumb. */
@Composable
fun FormPage(
    title: String, saveText: String, canSave: Boolean, hint: String, changed: Boolean,
    onBack: () -> Unit, onSave: () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    var askLeave by remember { mutableStateOf(false) }
    val leave = { if (changed) askLeave = true else onBack() }
    BackHandler { leave() }
    Scaffold(Modifier.imePadding(), bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding(), Alignment.Center) {
                Column(Modifier.widthIn(max = WIDEST).fillMaxWidth().padding(20.dp, 12.dp)) {
                    if (!canSave) Quiet(hint, Modifier.padding(bottom = 10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ leave() }, Modifier.heightIn(min = 56.dp), shape = ROUND) { Text("Cancel") }
                        MainButton(saveText, Modifier.weight(1f), enabled = canSave, onClick = onSave)
                    }
                }
            }
        }
    }) { inner -> Page(inner) { PageTitle(title); content() } }
    if (askLeave) AlertDialog(onDismissRequest = { askLeave = false },
        title = { Text("Leave without saving?") }, text = { Text("Your answers on this page will be lost.") },
        confirmButton = { TextButton({ askLeave = false }) { Text("Keep editing") } },
        dismissButton = { TextButton({ askLeave = false; onBack() }) { Text("Leave") } })
}

// ---------- text ----------

@Composable
fun PageTitle(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier,
    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Gap(size: Int) = Spacer(Modifier.height(size.dp))

/** The space above a question is larger than the space below it, so each answer clearly belongs to one. */
@Composable
fun Question(text: String, help: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.padding(top = 28.dp)) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    if (help != null) Quiet(help, Modifier.padding(top = 2.dp))
    Gap(10)
    content()
}

// ---------- buttons, groups and rows ----------

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true,
               big: Boolean = false, colors: ButtonColors = ButtonDefaults.buttonColors(), onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, shape = ROUND, colors = colors) {
        Text(text, textAlign = TextAlign.Center, style = if (big) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge) }

@Composable
fun SecondButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), shape = ROUND) { Text(text, textAlign = TextAlign.Center) }

@Composable
fun Group(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainer,
          ink: Color = MaterialTheme.colorScheme.onSurface, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = color, contentColor = ink) { Column(content = content) }

@Composable
fun Divide() = HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.outlineVariant)

/** One entry of a day: what it is, what was saved, and what a tap does. */
@Composable
fun EntryRow(title: String, detail: String?, action: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(18.dp, 12.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (detail != null) Quiet(detail)
        }
        Text(action, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }

// ---------- answers ----------

/**
 * One answer you can tap. `within` marks the steps below the chosen one on a scale, so
 * "6 out of 10" also looks like more than half.
 */
@Composable
fun Cell(text: String, on: Boolean, spoken: String?, modifier: Modifier = Modifier, within: Boolean = false,
         pain: Boolean = false, left: Boolean = false, onTap: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val short = text.length <= 3          // "10" must stay on one line, also with large text
    val back by animateColorAsState(when {
        on -> if (pain) c.tertiary else c.primary
        within -> if (pain) c.tertiaryContainer else c.primaryContainer
        else -> c.surfaceContainer
    }, label = "answer")
    val ink = when {
        on -> if (pain) c.onTertiary else c.onPrimary
        within -> if (pain) c.onTertiaryContainer else c.onPrimaryContainer
        else -> c.onSurface
    }
    Box(modifier.clip(CELL).background(back).border(1.dp, if (on || within) Color.Transparent else c.outline, CELL)
        .toggleable(on, role = Role.Checkbox) { onTap() }
        .then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier)
        .heightIn(min = 52.dp).padding(horizontal = if (left) 14.dp else if (short) 1.dp else 6.dp, vertical = 8.dp),
        if (left) Alignment.CenterStart else Alignment.Center) {
        Text(text, color = ink, softWrap = !short, textAlign = if (left) TextAlign.Start else TextAlign.Center, style = MaterialTheme.typography.labelLarge)
    }
}

/** Answers in equal columns: easy to scan and to hit. `cell` draws one. */
@Composable
fun <T> Grid(items: List<T>, columns: Int, modifier: Modifier = Modifier, cell: @Composable (T, Modifier) -> Unit) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in items.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            for (x in row) cell(x, Modifier.weight(1f).fillMaxHeight())
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

/** Pick one. Nothing is chosen to begin with, so the app never nudges the answer. Tap again to clear. */
@Composable
fun <T> PickOne(options: List<Pair<T, String>>, chosen: T?, name: String, columns: Int = options.size, onPick: (T?) -> Unit) =
    Grid(options, columns) { (value, label), m ->
        Cell(label, value == chosen, "$name: $label", m, left = columns == 1) { onPick(if (value == chosen) null else value) }
    }

@Composable
fun YesNo(chosen: Boolean?, name: String, onPick: (Boolean?) -> Unit) =
    PickOne(listOf(true to "Yes", false to "No"), chosen, name, onPick = onPick)

/** Numbers in two rows of five. A scale that starts at 0 gets a tall 0 in front of them. */
@Composable
fun Scale(from: Int, to: Int, low: String, high: String, chosen: Int?, name: String,
          pain: Boolean = false, onPick: (Int?) -> Unit) = Column {
    val number: @Composable (Int, Modifier) -> Unit = { i, m ->
        Cell("$i", i == chosen, "$name: $i", m, within = chosen != null && i < chosen, pain = pain) { onPick(if (i == chosen) null else i) }
    }
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        if (from == 0) number(0, Modifier.weight(1f).fillMaxHeight())
        Grid((1..to).toList(), 5, Modifier.weight(5f), number)
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) { Quiet("$from $low"); Quiet("$to $high") }
}

/** Starts empty: "None" saves a real 0, + starts at 1. Taking one away from 0 clears the answer. */
@Composable
fun Stepper(value: Int?, name: String, unit: String, max: Int = 30, onChange: (Int?) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name); Quiet(unit) }
        if (value == null) Cell("None", false, "None: $name", Modifier.widthIn(min = 112.dp)) { onChange(0) }
        else {
            Cell("−", false, "Less: $name", Modifier.widthIn(min = 52.dp)) { onChange(if (value == 0) null else value - 1) }
            Text("$value", Modifier.widthIn(min = 44.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        }
        Cell("+", false, "More: $name", Modifier.widthIn(min = 52.dp)) { onChange(minOf((value ?: 0) + 1, max)) }
    }

// ---------- dates and times ----------

@Composable
private fun Tile(text: String, label: String?, modifier: Modifier, empty: Boolean = false, onClick: () -> Unit) =
    Column(modifier.clip(CELL).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outline, CELL)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(14.dp, 10.dp), Arrangement.Center) {
        if (label != null) Quiet(label)
        Text(text, color = if (empty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeTile(minutes: Int?, startAt: Int, modifier: Modifier = Modifier, label: String? = null, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Tile(minutes?.let { clockText(it) } ?: "Choose time", label, modifier, empty = minutes == null) { open = true }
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
fun DateTile(day: LocalDate, modifier: Modifier = Modifier, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Tile(day.format(DateTimeFormatter.ofPattern("EEE d MMM")), null, modifier) { open = true }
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
