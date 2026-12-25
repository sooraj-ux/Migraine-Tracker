package com.soorajux.migrainelog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soorajux.migrainelog.logic.DayStatus
import com.soorajux.migrainelog.logic.Log
import com.soorajux.migrainelog.logic.attacksOn
import com.soorajux.migrainelog.logic.counts
import com.soorajux.migrainelog.logic.status
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val WORDS = mapOf(
    DayStatus.HEADACHE to "Headache", DayStatus.TREATED_EARLY to "Treated early, no headache",
    DayStatus.CLEAR to "Logged, no headache", DayStatus.NOT_LOGGED to "Not logged")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(vm: LogViewModel, log: Log, inner: PaddingValues, open: (String) -> Unit) = Page(inner) {
    val today = vm.today()
    var shown by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var picked by rememberSaveable { mutableStateOf(today.toString()) }
    val month = YearMonth.parse(shown)

    PageTitle(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")))
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.SpaceBetween) {
        TextButton({ shown = month.minusMonths(1).toString() }, contentPadding = PaddingValues(0.dp, 12.dp)) { Text("Earlier month") }
        if (month < YearMonth.from(today)) TextButton({ shown = month.plusMonths(1).toString() },
            contentPadding = PaddingValues(0.dp, 12.dp)) { Text("Later month") }
    }

    Row { for (d in listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"))
        Text(d, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false) }
    Gap(4)
    val lead = month.atDay(1).dayOfWeek.value - 1
    val cells = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    for (week in cells.chunked(7)) Row(Modifier.padding(bottom = 12.dp)) {
        for (d in week) if (d == null || d > today) FutureCell(d, Modifier.weight(1f)) else
            DayCell(d, log.status(d, vm.zone), d in log.periods && vm.trackPeriods, d.toString() == picked, d == today, Modifier.weight(1f)) {
                picked = d.toString()
            }
        repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
    }
    FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(18.dp), Arrangement.spacedBy(6.dp)) {
        for ((s, words) in WORDS) Row(verticalAlignment = Alignment.CenterVertically) {
            DayMark(s, Modifier.size(30.dp, 16.dp)); Quiet(words, Modifier.padding(start = 8.dp)) }
        if (vm.trackPeriods) Quiet("P  Period started")
    }

    DayPart(vm, log, LocalDate.parse(picked), open)      // right under the calendar, where the tap happened

    val end = minOf(month.atEndOfMonth(), today)
    if (!month.atDay(1).isAfter(end)) {
        val c = log.counts(month.atDay(1), end, vm.zone)
        SectionTitle(if (end == today) "This month so far" else month.format(DateTimeFormatter.ofPattern("MMMM 'in numbers'")),
            Modifier.padding(top = 32.dp, bottom = 8.dp))
        Line("Headache days", "${c.headache}"); Line("Days with headache medicine", "${c.medicine}")
        Line("Days logged", "${c.logged} of ${c.days}")
        val missing = c.days - c.logged
        if (missing > 0) Quiet((if (missing == 1) "1 day without an entry is unknown" else "$missing days without an entry are unknown") +
            ", so the real numbers may be higher.", Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Line(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.SpaceBetween) {
    Text(name, Modifier.weight(1f)); Text(value, style = MaterialTheme.typography.titleMedium) }

@Composable
private fun FutureCell(d: LocalDate?, modifier: Modifier) = Box(modifier.heightIn(min = 54.dp).padding(top = 6.dp), Alignment.TopCenter) {
    if (d != null) Text("${d.dayOfMonth}", color = MaterialTheme.colorScheme.outline, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun DayCell(d: LocalDate, s: DayStatus, period: Boolean, picked: Boolean, today: Boolean, modifier: Modifier, tap: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val pill = RoundedCornerShape(9.dp)
    Column(modifier.heightIn(min = 54.dp).clickable(onClick = tap)
        .clearAndSetSemantics {
            contentDescription = "${d.pretty()}: ${WORDS[s]}" + if (period) ", period started" else ""
            selected = picked; onClick { tap(); true }
        }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (period) "${d.dayOfMonth} P" else "${d.dayOfMonth}",
            Modifier.padding(top = 2.dp).clip(pill).background(if (picked) c.primary else c.background)
                .then(if (today && !picked) Modifier.border(1.5.dp, c.primary, pill) else Modifier)
                .widthIn(min = 32.dp).padding(horizontal = 5.dp, vertical = 4.dp),
            color = if (picked) c.onPrimary else c.onSurface, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
            style = if (picked || today) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
        DayMark(s, Modifier.fillMaxWidth().height(22.dp))
    }
}

@Composable
private fun DayPart(vm: LogViewModel, log: Log, day: LocalDate, open: (String) -> Unit) {
    val c = log.checkIns[day]
    SectionTitle(day.pretty(), Modifier.padding(top = 28.dp))
    Quiet(WORDS.getValue(log.status(day, vm.zone)), Modifier.padding(bottom = 10.dp))
    Group {
        for (a in log.attacksOn(day, vm.zone)) { AttackRow(vm, a, day) { open("attack:${a.uid}") }; Divide() }
        EntryRow("Check-in", c?.summary() ?: "Not logged", if (c == null) "Add" else "Change") { open("checkin:$day") }
        Divide()
        SleepRow(log.sleep[day], "Sleep the night before") { open("sleep:$day") }
        if (vm.trackPeriods) {
            Divide()
            SwitchRow("Period started this day", null, day in log.periods) { vm.setPeriodStart(day, it) }
        }
    }
    Gap(10)
    SecondButton("Add an attack") { open("newattack:$day") }
}

/** The whole row switches, not only the small switch at its end. */
@Composable
fun SwitchRow(title: String, detail: String?, on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change).heightIn(min = 64.dp).padding(18.dp, 12.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); if (detail != null) Quiet(detail) }
        Switch(on, null)
    }
