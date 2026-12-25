package com.soorajux.migrainelog.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soorajux.migrainelog.data.Kind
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

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ shown = month.minusMonths(1).toString() }) { Text("Earlier") }
        Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        TextButton({ shown = month.plusMonths(1).toString() }, enabled = month < YearMonth.from(today)) { Text("Later") }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row { for (d in listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"))
            Text(d, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val lead = month.atDay(1).dayOfWeek.value - 1
        val cells = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        for (week in cells.chunked(7)) Row {
            for (d in week) if (d == null || d > today) FutureCell(d, Modifier.weight(1f)) else
                DayCell(d, log.status(d, vm.zone), d in log.periods && vm.trackPeriods, d.toString() == picked, Modifier.weight(1f)) {
                    picked = d.toString()
                }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((s, words) in WORDS) Row(verticalAlignment = Alignment.CenterVertically) { Mark(s); Quiet(words, Modifier.padding(start = 6.dp)) }
        if (vm.trackPeriods) Quiet("P  Period started")
    }

    val end = minOf(month.atEndOfMonth(), today)
    if (!month.atDay(1).isAfter(end)) {
        val c = log.counts(month.atDay(1), end, vm.zone)
        Panel {
            Text("This month so far".takeIf { end == today } ?: "That month", style = MaterialTheme.typography.titleMedium)
            Line("Headache days", "${c.headache}"); Line("Days with headache medicine", "${c.medicine}")
            Line("Days logged", "${c.logged} of ${c.days}")
            if (c.logged < c.days) Quiet("The ${c.days - c.logged} days without an entry are unknown, so the real numbers may be higher.")
        }
    }
    DayPanel(vm, log, LocalDate.parse(picked), open)
}

@Composable
private fun Line(name: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(name); Text(value) }

@Composable
private fun FutureCell(d: LocalDate?, modifier: Modifier) = Column(modifier.heightIn(min = 54.dp).padding(top = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally) {
    if (d != null) Text("${d.dayOfMonth}", color = MaterialTheme.colorScheme.outlineVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun DayCell(d: LocalDate, s: DayStatus, period: Boolean, picked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val ring = if (picked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
    Column(modifier.heightIn(min = 54.dp).clip(shape).then(ring).clickable(onClick = onClick)
        .clearAndSetSemantics { contentDescription = "${d.pretty()}: ${WORDS[s]}" + if (period) ", period started" else "" }
        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (period) "${d.dayOfMonth} P" else "${d.dayOfMonth}", style = MaterialTheme.typography.bodyMedium)
        Mark(s)
    }
}

/** Shapes, not only colours, tell the four kinds of day apart. */
@Composable
private fun Mark(s: DayStatus) {
    val amber = MaterialTheme.colorScheme.tertiary; val teal = MaterialTheme.colorScheme.primary
    val faint = MaterialTheme.colorScheme.outline
    Canvas(Modifier.size(16.dp)) {
        val w = size.width; val line = 2.dp.toPx()
        when (s) {
            DayStatus.HEADACHE -> drawCircle(amber, w * .46f)
            DayStatus.TREATED_EARLY -> {
                drawCircle(amber, w * .4f, style = Stroke(line))
                drawArc(amber, 90f, 180f, true, Offset(w * .1f, w * .1f), Size(w * .8f, w * .8f))
            }
            DayStatus.CLEAR -> {
                drawLine(teal, Offset(w * .15f, w * .55f), Offset(w * .42f, w * .8f), line, StrokeCap.Round)
                drawLine(teal, Offset(w * .42f, w * .8f), Offset(w * .88f, w * .25f), line, StrokeCap.Round)
            }
            DayStatus.NOT_LOGGED -> drawLine(faint, Offset(w * .3f, w * .5f), Offset(w * .7f, w * .5f), line, StrokeCap.Round)
        }
    }
}

@Composable
private fun DayPanel(vm: LogViewModel, log: Log, day: LocalDate, open: (String) -> Unit) = Panel {
    Text(day.pretty(), style = MaterialTheme.typography.titleMedium)
    Quiet(WORDS.getValue(log.status(day, vm.zone)))
    for (a in log.attacksOn(day, vm.zone)) OutlinedButton({ open("attack:${a.uid}") }, Modifier.fillMaxWidth()) {
        Text((if (a.kind == Kind.HEADACHE) "Headache" else "Treated early") + (a.severity?.let { ", $it out of 10" } ?: "") + ": open")
    }
    val c = log.checkIns[day]; val s = log.sleep[day]
    c?.stress?.let { Line("Stress", "$it out of 10") }
    s?.let { Line("Sleep", "%.1f h, woke %d×".format(it.hours, it.awakenings)) }
    if (vm.trackPeriods) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("Period started this day"); Switch(day in log.periods, { vm.setPeriodStart(day, it) })
    }
    TextButton({ open("newattack:$day") }) { Text("Add an attack") }
    TextButton({ open("checkin:$day") }) { Text(if (c == null) "Add a check-in" else "Change check-in") }
    TextButton({ open("sleep:$day") }) { Text(if (s == null) "Add sleep" else "Change sleep") }
}
