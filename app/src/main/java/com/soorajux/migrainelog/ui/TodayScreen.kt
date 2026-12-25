package com.soorajux.migrainelog.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import com.soorajux.migrainelog.data.Attack
import com.soorajux.migrainelog.data.CheckIn
import com.soorajux.migrainelog.data.Kind
import com.soorajux.migrainelog.data.Sleep
import com.soorajux.migrainelog.logic.DayStatus
import com.soorajux.migrainelog.logic.Log
import com.soorajux.migrainelog.logic.attacksOn
import com.soorajux.migrainelog.logic.counts
import com.soorajux.migrainelog.logic.day
import com.soorajux.migrainelog.logic.status
import com.soorajux.migrainelog.logic.stillOpen
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun TodayScreen(vm: LogViewModel, log: Log, inner: PaddingValues, goTab: (String) -> Unit,
                tell: (String, () -> Unit) -> Unit, open: (String) -> Unit) = Page(inner) {
    val day = vm.today()
    val attacks = log.attacksOn(day, vm.zone)
    val stillOn = log.stillOpen(vm.now(), vm.zone).filter { it !in attacks }
    PageTitle(day.pretty())
    TwoWeeks(vm, log, day) { goTab("history") }

    // An attack comes first: someone in pain should not have to look for the button.
    Gap(24)
    MainButton("Log an attack", Modifier.heightIn(min = 72.dp), big = true, colors = ButtonDefaults.buttonColors(
        MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)) { open("newattack:$day") }

    if (attacks.isNotEmpty() || stillOn.isNotEmpty()) {
        Gap(12)
        Group {
            (stillOn + attacks).forEachIndexed { i, a ->
                if (i > 0) Divide()
                AttackRow(vm, a, day) { open("attack:${a.uid}") }
            }
        }
    }

    // In the morning last night's sleep is freshest; in the evening the check-in is due.
    val hour = Instant.ofEpochMilli(vm.now()).atZone(vm.zone).hour
    val evening = hour >= 16 || hour < 4
    Gap(12)
    Group {
        if (evening) { CheckInPart(vm, log.checkIns[day], day, attacks.isEmpty(), tell, open); Divide() }
        SleepRow(log.sleep[day]) { open("sleep:$day") }
        if (!evening) { Divide(); CheckInPart(vm, log.checkIns[day], day, attacks.isEmpty(), tell, open) }
        if (!vm.reminderOn) { Divide(); EntryRow("Evening reminder", "Off", "Set up") { goTab("settings") } }
    }

    val month = log.counts(day.minusDays(29), day, vm.zone)
    DoctorNotes(month.headache, month.medicine)
    if (month.logged > 0) Quiet("You logged ${month.logged} of the last 30 days. Missing a day is fine: it counts as unknown.",
        Modifier.padding(top = 20.dp))
}

/** The last 14 days as one horizon. A tap opens History. */
@Composable
private fun TwoWeeks(vm: LogViewModel, log: Log, today: LocalDate, tap: () -> Unit) {
    val days = (13L downTo 0L).map { log.status(today.minusDays(it), vm.zone) }
    fun n(s: DayStatus) = days.count { it == s }
    val spoken = "Last 14 days: ${n(DayStatus.HEADACHE)} with a headache, ${n(DayStatus.TREATED_EARLY)} treated early, " +
        "${n(DayStatus.CLEAR)} without a headache, ${n(DayStatus.NOT_LOGGED)} not logged. Open History"
    Column(Modifier.fillMaxWidth().clickable(onClick = tap)
        .clearAndSetSemantics { contentDescription = spoken; onClick { tap(); true } }.padding(vertical = 12.dp)) {
        HorizonStrip(days)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
            Quiet(today.minusDays(13).format(DateTimeFormatter.ofPattern("d MMM"))); Quiet("Today")
        }
        Quiet(if (days.all { it == DayStatus.NOT_LOGGED }) "Your last two weeks. The line fills in as you log; dots mean nothing was logged."
              else if (n(DayStatus.HEADACHE) + n(DayStatus.TREATED_EARLY) > 0) "A sun marks an attack. Dots mean nothing was logged."
              else "Dots mean nothing was logged.", Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun CheckInPart(vm: LogViewModel, c: CheckIn?, day: LocalDate, noAttack: Boolean, tell: (String, () -> Unit) -> Unit, open: (String) -> Unit) {
    if (c != null) return EntryRow("Evening check-in", c.summary(), if (c.quick) "Add detail" else "Change") { open("checkin:$day") }
    Column(Modifier.padding(18.dp, 14.dp, 18.dp, 18.dp)) {
        Text("Evening check-in", style = MaterialTheme.typography.titleMedium)
        Quiet("Best done once the day is nearly over.")
        Gap(14)
        MainButton("Start check-in") { open("checkin:$day") }
        if (noAttack) { Gap(12); SecondButton("No headache, no symptoms today") { vm.saveFine(day); tell("Check-in saved") { vm.removeCheckIn(day) } } }
    }
}

fun CheckIn.summary() = when {
    quick -> "No headache, no symptoms"
    else -> (if (headache) "Headache" else "No headache") + (stress?.let { ", stress $it out of 10" } ?: "")
}
fun Sleep.summary() = "%.1f hours, ".format(hours) + when (awakenings) { 0 -> "slept through"; 1 -> "woke once"; else -> "woke $awakenings times" }

@Composable
fun SleepRow(s: Sleep?, title: String = "Last night's sleep", onClick: () -> Unit) =
    EntryRow(title, s?.summary() ?: "Not logged", if (s == null) "Add" else "Change", onClick)

@Composable
fun AttackRow(vm: LogViewModel, a: Attack, day: LocalDate, onClick: () -> Unit) {
    val t = Instant.ofEpochMilli(a.startAt).atZone(vm.zone)
    val from = a.day(vm.zone)
    val time = if (!a.startKnown) "time not known"
        else clockText(t.hour * 60 + t.minute) + if (t.toLocalDate() != from) ", after midnight" else ""
    val at = if (from == day) time.replaceFirstChar { it.uppercase() } else "${from.format(DateTimeFormatter.ofPattern("EEE d MMM"))}, $time"
    if (a.kind == Kind.EARLY) EntryRow("Medicine before any pain", "$at. If pain followed, change it.", "Change", onClick)
    else EntryRow("Headache", at + (a.severity?.let { ", $it out of 10" } ?: "") + if (a.endAt == null) ". No end logged." else "", "Change", onClick)
}

/** Two gentle notes, based only on what was logged. Limits: ICHD-3 (10 medicine days, 15 headache days a month). */
@Composable
fun DoctorNotes(headacheDays: Int, medicineDays: Int) {
    if (medicineDays >= 8) Note("You took headache medicine on $medicineDays of the last 30 days",
        "Using some headache medicines on 10 or more days a month can itself cause headaches. A doctor or pharmacist can check yours.")
    if (headacheDays >= 15) Note("Headaches on $headacheDays of the last 30 days",
        "With headaches this often, it's worth seeing a doctor. You can show them your History.")
}

@Composable
fun Note(title: String, text: String) {
    Gap(12)
    Group(color = MaterialTheme.colorScheme.tertiaryContainer, ink = MaterialTheme.colorScheme.onTertiaryContainer) {
        Column(Modifier.padding(18.dp, 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
