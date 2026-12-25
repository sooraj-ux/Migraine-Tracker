package com.soorajux.migrainelog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.soorajux.migrainelog.data.Attack
import com.soorajux.migrainelog.data.CheckIn
import com.soorajux.migrainelog.data.Kind
import com.soorajux.migrainelog.data.SYMPTOMS
import com.soorajux.migrainelog.data.Sleep
import com.soorajux.migrainelog.logic.Log
import com.soorajux.migrainelog.logic.attacksOn
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/* The three forms. `rememberSaveable` keeps half-filled answers when the phone is turned. */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CheckInScreen(vm: LogViewModel, log: Log, day: LocalDate, done: () -> Unit, logAttack: () -> Unit) {
    val old = log.checkIns[day]
    val attackLogged = log.attacksOn(day, vm.zone).any { it.kind == Kind.HEADACHE }
    var headache by rememberSaveable { mutableStateOf(old?.headache ?: if (attackLogged) true else null) }
    var stress by rememberSaveable { mutableStateOf(old?.stress) }
    var mood by rememberSaveable { mutableStateOf(old?.mood) }
    var symptoms by rememberSaveable { mutableStateOf(old?.symptoms) }     // null = not answered yet
    var caffeine by rememberSaveable { mutableStateOf(old?.caffeine) }
    var alcohol by rememberSaveable { mutableStateOf(old?.alcohol) }
    var water by rememberSaveable { mutableStateOf(old?.water) }
    var meal by rememberSaveable { mutableStateOf(old?.skippedMeal) }

    FormPage(if (day == vm.today()) "How was today?" else "How was ${day.pretty()}?", done,
        canSave = headache != null, hint = "Answer the headache question to save. The rest is optional.",
        onSave = {
            vm.save(CheckIn(day = "$day", enteredAt = 0, zone = "", quick = false, headache = headache == true,
                stress = stress, mood = mood, symptoms = symptoms, caffeine = caffeine, alcohol = alcohol,
                skippedMeal = meal, water = water))
            if (headache == true && !attackLogged) logAttack() else done()
        }) {
        if (day != vm.today()) Quiet("You're filling this in later. It's saved for your history, and marked as added late.")
        Question("Any headache?") { YesNo(headache, "Headache") { headache = it } }
        Question("Stress") { Scale(0, 10, "none", "worst", stress, "Stress") { stress = it } }
        Question("Did you notice any of these?") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val on = symptoms?.split(" ")?.filter { it.isNotEmpty() }?.toSet()
                for ((key, label) in SYMPTOMS) FilterChip(selected = on != null && key in on, onClick = {
                    val s = on ?: emptySet()
                    symptoms = SYMPTOMS.map { it.first }.filter { it in (if (key in s) s - key else s + key) }
                        .joinToString(" ").ifEmpty { null }
                }, label = { Text(label, Modifier.padding(vertical = 10.dp)) })
                FilterChip(selected = symptoms == "", onClick = { symptoms = if (symptoms == "") null else "" },
                    label = { Text("None of these", Modifier.padding(vertical = 10.dp)) })
            }
        }
        Question("Mood") { Scale(1, 5, "low", "good", mood, "Mood") { mood = it } }
        Question("Food and drink today") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Stepper(caffeine, "Coffee or tea (cups)") { caffeine = it }
                Stepper(alcohol, "Alcohol (drinks)") { alcohol = it }
                Stepper(water, "Water (glasses)") { water = it }
            }
        }
        Question("Did you skip a meal?") { YesNo(meal, "Skipped a meal") { meal = it } }
    }
}

@Composable
fun SleepScreen(vm: LogViewModel, log: Log, day: LocalDate, done: () -> Unit) {
    val old = log.sleep[day]
    var bed by rememberSaveable { mutableStateOf(old?.bed) }
    var wake by rememberSaveable { mutableStateOf(old?.wake) }
    var times by rememberSaveable { mutableStateOf(old?.awakenings) }
    FormPage(if (day == vm.today()) "Last night's sleep" else "Sleep before ${day.pretty()}", done,
        canSave = bed != null && wake != null && times != null, hint = "Answer all three to save.",
        onSave = { vm.save(Sleep(day = "$day", enteredAt = 0, zone = "", bed = bed!!, wake = wake!!, awakenings = times!!)); done() }) {
        Question("Fell asleep around") { TimeButton(bed, "Choose time", 23 * 60) { bed = it } }
        Question("Woke up around") { TimeButton(wake, "Choose time", 7 * 60) { wake = it } }
        Question("Times you woke during the night") {
            PickOne((0..5).map { it to if (it == 5) "5+" else "$it" }, times, "Woke up") { times = it }
        }
    }
}

@Composable
fun AttackScreen(vm: LogViewModel, old: Attack?, day: LocalDate, done: () -> Unit) {
    val opened = rememberSaveable { vm.now() }
    val first = old?.startAt ?: if (day == vm.today()) opened else day.atTime(12, 0).atZone(vm.zone).toInstant().toEpochMilli()
    var kind by rememberSaveable { mutableStateOf(old?.kind) }
    var start by rememberSaveable { mutableStateOf(first) }
    var end by rememberSaveable { mutableStateOf(old?.endAt) }
    var severity by rememberSaveable { mutableStateOf(old?.severity) }
    var aura by rememberSaveable { mutableStateOf(old?.aura) }
    var medicine by rememberSaveable { mutableStateOf(old?.medicine) }
    var name by rememberSaveable { mutableStateOf(old?.medicineName ?: "") }
    var painStarted by rememberSaveable { mutableStateOf(old?.painStarted) }
    var helped by rememberSaveable { mutableStateOf(old?.helped) }
    var askDelete by rememberSaveable { mutableStateOf(false) }

    val early = kind == Kind.EARLY
    val took = early || medicine == true
    val timeProblem = when {
        start > vm.now() -> "The start time is in the future."
        end != null && end!! < start -> "The end is before the start."
        else -> null
    }
    val painMissing = !early && took && painStarted == null
    fun made(deleted: Boolean = false) = Attack(
        uid = old?.uid ?: UUID.randomUUID().toString(), enteredAt = 0, zone = "", kind = kind ?: Kind.HEADACHE,
        startAt = start, endAt = if (early) null else end, severity = if (early) null else severity, aura = aura,
        medicine = took, medicineName = if (took) name.trim() else "",
        painStarted = if (early) false else if (took) painStarted else null, helped = if (took) helped else null, deleted = deleted)

    FormPage(if (old == null) "Log an attack" else "Attack details", done,
        canSave = kind != null && timeProblem == null && !painMissing,
        hint = timeProblem ?: if (kind == null) "Choose what happened. You can add the rest later." else "Say whether the pain had started when you took it.",
        onSave = { vm.save(made()); done() }) {

        Question("What happened?") {
            PickOne(listOf(Kind.HEADACHE to "I have or had a headache", Kind.EARLY to "Only warning signs, and I took medicine"),
                kind, "What happened") { kind = it }
        }
        if (early) Quiet("If a headache comes later, open this entry again and change it.")
        Question(if (early) "When did you take it?" else "When did the pain start?") { Moment(vm, start) { start = it } }

        if (kind == Kind.HEADACHE) {
            Question("How bad was it at its worst?") { Scale(1, 10, "mild", "worst", severity, "Pain") { severity = it } }
            Question("Aura?", "Flashing lights, zigzags, blind spots, tingling or trouble speaking.") { YesNo(aura, "Aura") { aura = it } }
            Question("Did you take medicine for it?") { YesNo(medicine, "Medicine") { medicine = it } }
        }
        if (took) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Which medicine? (optional)") }, singleLine = true)
            if (!early) Question("Had the pain started when you took it?") { YesNo(painStarted, "Pain had started") { painStarted = it } }
            Question("Did it help?") {
                PickOne(listOf("yes" to "Yes", "partly" to "Partly", "no" to "No"), helped, "Helped") { helped = it }
            }
        }
        if (kind == Kind.HEADACHE) Question("Is it over?") {
            if (end == null) PickOne(listOf(true to "It's over"), null, "Over") { end = maxOf(vm.now(), start) }
            else Column {
                Moment(vm, end!!) { end = it }
                TextButton({ end = null }) { Text("Not over yet") }
            }
        }
        Quiet("Get urgent medical help for a sudden, worst-ever headache, or one with weakness, confusion, trouble speaking that is new for you, fever or a stiff neck.")
        if (old != null) TextButton({ askDelete = true }) { Text("Delete this attack", color = MaterialTheme.colorScheme.error) }
    }
    if (askDelete) AlertDialog(onDismissRequest = { askDelete = false },
        title = { Text("Delete this attack?") }, text = { Text("It will disappear from your history and counts.") },
        confirmButton = { TextButton({ vm.save(old!!.copy(deleted = true)); done() }) { Text("Delete") } },
        dismissButton = { TextButton({ askDelete = false }) { Text("Keep it") } })
}

/** A date button and a time button that together make one moment. */
@Composable
private fun Moment(vm: LogViewModel, at: Long, onChange: (Long) -> Unit) {
    val t = Instant.ofEpochMilli(at).atZone(vm.zone)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DateButton(t.toLocalDate()) { onChange(t.with(it).toInstant().toEpochMilli()) }
        val m = t.hour * 60 + t.minute
        TimeButton(m, "", m) { onChange(t.withHour(it / 60).withMinute(it % 60).toInstant().toEpochMilli()) }
    }
}
