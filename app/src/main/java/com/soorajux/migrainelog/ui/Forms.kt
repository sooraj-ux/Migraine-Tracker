package com.soorajux.migrainelog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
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
import com.soorajux.migrainelog.logic.DAY_ENDS_AT_HOUR
import com.soorajux.migrainelog.logic.Log
import com.soorajux.migrainelog.logic.attacksOn
import com.soorajux.migrainelog.logic.day
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/*
 * The three forms. `rememberSaveable` keeps half-filled answers when the phone is turned.
 * Each form remembers how it looked when it opened (`first`), so Cancel only asks
 * "Leave without saving?" when something was really changed.
 */

@Composable
fun CheckInScreen(vm: LogViewModel, log: Log, day: LocalDate, done: (String?) -> Unit, logAttack: () -> Unit) {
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
    var same by rememberSaveable { mutableStateOf(old?.sameAttack) }
    var askRemove by rememberSaveable { mutableStateOf(false) }
    // An earlier attack without an end may still be going on today. Guessing would count one attack twice.
    val earlier = if (attackLogged) null else log.attacks.find {
        it.kind == Kind.HEADACHE && it.endAt == null && it.day(vm.zone) in day.minusDays(3)..day.minusDays(1) }
    val askSame = headache == true && earlier != null
    val now = listOf(headache, stress, mood, symptoms, caffeine, alcohol, water, meal, same).toString()
    val first = rememberSaveable { now }

    FormPage(if (day == vm.today()) "How was today?" else "How was ${day.pretty()}?", "Save check-in",
        canSave = headache != null && !(askSame && same == null), changed = now != first,
        hint = if (askSame) "Say if it's the same attack to save." else "Answer the headache question to save.",
        onBack = { done(null) }, onSave = {
            val still = if (askSame) same else null
            vm.save(CheckIn(day = "$day", enteredAt = 0, zone = "", quick = false, headache = headache == true,
                stress = stress, mood = mood, symptoms = symptoms, caffeine = caffeine, alcohol = alcohol,
                skippedMeal = meal, water = water, sameAttack = still))
            if (headache == true && !attackLogged && still != true) logAttack() else done("Check-in saved")
        }) {
        if (day != vm.today()) Quiet("You're filling this in later. It's saved for your history, and marked as added late.",
            Modifier.padding(top = 6.dp))
        Question("Any headache?") {
            YesNo(headache, "Headache") { headache = it }
            if (headache == true && !attackLogged && (!askSame || same == false))
                Quiet("Saving opens the attack form next.", Modifier.padding(top = 8.dp))
        }
        if (askSame) Question("Is it the attack from ${earlier!!.day(vm.zone).format(SHORT_DAY)}?", "That one has no end logged.") {
            PickOne(listOf(true to "Same attack", false to "A new one"), same, "Attack") { same = it }
        }

        SectionTitle("The rest is optional", Modifier.padding(top = 36.dp))
        Question("Stress") { Scale(0, 10, "none", "worst", stress, "Stress") { stress = it } }
        Question("Did you notice any of these?") {
            val on = symptoms?.split(" ")?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
            Grid(SYMPTOMS + ("" to "None of these"), 2) { (key, label), m ->
                if (key == "") Cell(label, symptoms == "", null, m, left = true) { symptoms = if (symptoms == "") null else "" }
                else Cell(label, key in on, null, m, left = true) {
                    symptoms = SYMPTOMS.map { it.first }.filter { it in (if (key in on) on - key else on + key) }
                        .joinToString(" ").ifEmpty { null }
                }
            }
        }
        Question("Mood") { Scale(1, 5, "low", "good", mood, "Mood") { mood = it } }
        Question("Food and drink today") {
            Stepper(caffeine, "Coffee or tea", "cups") { caffeine = it }
            Stepper(alcohol, "Alcohol", "drinks") { alcohol = it }
            Stepper(water, "Water", "glasses") { water = it }
        }
        Question("Did you skip a meal?") { YesNo(meal, "Skipped a meal") { meal = it } }
        if (old != null) TextButton({ askRemove = true }, Modifier.padding(top = 16.dp)) {
            Text("Remove this check-in", color = MaterialTheme.colorScheme.error) }
    }
    if (askRemove) AlertDialog(onDismissRequest = { askRemove = false },
        title = { Text("Remove this check-in?") }, text = { Text("The day will count as not logged, unless it has an attack.") },
        confirmButton = { TextButton({ vm.removeCheckIn(day); done("Check-in removed") }) { Text("Remove") } },
        dismissButton = { TextButton({ askRemove = false }) { Text("Keep it") } })
}

@Composable
fun SleepScreen(vm: LogViewModel, log: Log, day: LocalDate, done: (String?) -> Unit) {
    val old = log.sleep[day]
    var bed by rememberSaveable { mutableStateOf(old?.bed) }
    var wake by rememberSaveable { mutableStateOf(old?.wake) }
    var times by rememberSaveable { mutableStateOf(old?.awakenings) }
    val now = "$bed $wake $times"
    val first = rememberSaveable { now }
    FormPage(if (day == vm.today()) "Last night's sleep" else "Sleep before ${day.pretty()}", "Save sleep",
        canSave = bed != null && wake != null && times != null, hint = "Answer all three to save.", changed = now != first,
        onBack = { done(null) },
        onSave = { vm.save(Sleep(day = "$day", enteredAt = 0, zone = "", bed = bed!!, wake = wake!!, awakenings = times!!)); done("Sleep saved") }) {
        Question("When did you sleep?", "A rough time is fine.") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeTile(bed, 23 * 60, Modifier.weight(1f), "Fell asleep") { bed = it }
                TimeTile(wake, 7 * 60, Modifier.weight(1f), "Woke up") { wake = it }
            }
            if (bed != null && wake != null) {      // shows a mixed-up am and pm at once
                val m = Math.floorMod(wake!! - bed!!, 24 * 60)
                Quiet("That's ${m / 60} h ${m % 60} min.", Modifier.padding(top = 8.dp))
            }
        }
        Question("How often did you wake during the night?") {
            PickOne((0..5).map { it to if (it == 5) "5+" else "$it" }, times, "Woke up") { times = it }
        }
    }
}

@Composable
fun AttackScreen(vm: LogViewModel, old: Attack?, day: LocalDate, done: (String?) -> Unit) {
    val opened = rememberSaveable { vm.now() }
    val uid = rememberSaveable { old?.uid ?: UUID.randomUUID().toString() }
    val before = old?.let { Instant.ofEpochMilli(it.startAt).atZone(vm.zone) }
    var kind by rememberSaveable { mutableStateOf(old?.kind) }
    // The start: a day, plus a time or "not sure". A new attack has neither until you say so.
    var startDay by rememberSaveable { mutableStateOf("${before?.toLocalDate() ?: day}") }
    var startMin by rememberSaveable { mutableStateOf(if (old?.startKnown == true) before!!.hour * 60 + before.minute else null) }
    var unsure by rememberSaveable { mutableStateOf(old?.startKnown == false) }
    var end by rememberSaveable { mutableStateOf(old?.endAt) }
    var severity by rememberSaveable { mutableStateOf(old?.severity) }
    var aura by rememberSaveable { mutableStateOf(old?.aura) }
    var medicine by rememberSaveable { mutableStateOf(old?.medicine) }
    var name by rememberSaveable { mutableStateOf(old?.medicineName ?: "") }
    var painStarted by rememberSaveable { mutableStateOf(old?.painStarted) }
    var helped by rememberSaveable { mutableStateOf(old?.helped) }
    var askDelete by rememberSaveable { mutableStateOf(false) }
    val now = listOf(kind, startDay, startMin, unsure, end, severity, aura, medicine, name, painStarted, helped).toString()
    val first = rememberSaveable { now }

    val start: Long? = when {
        startMin != null -> LocalDate.parse(startDay).atTime(startMin!! / 60, startMin!! % 60)
        unsure -> LocalDate.parse(startDay).atTime(DAY_ENDS_AT_HOUR, 0)
        else -> null
    }?.atZone(vm.zone)?.toInstant()?.toEpochMilli()
    fun setStart(d: LocalDate, minutes: Int?) { startDay = "$d"; startMin = minutes; if (minutes != null) unsure = false }

    val early = kind == Kind.EARLY
    val took = early || medicine == true
    val timeProblem = when {
        start == null -> null
        start > vm.now() -> "The start time is in the future."
        end != null && end!! < start -> "The end is before the start."
        else -> null
    }
    val painMissing = !early && took && painStarted == null
    fun made(deleted: Boolean = false) = Attack(
        uid = uid, enteredAt = 0, zone = "", kind = kind ?: Kind.HEADACHE,
        startAt = start ?: opened, startKnown = !unsure, endAt = if (early) null else end, severity = if (early) null else severity, aura = aura,
        medicine = took, medicineName = if (took) name.trim() else "",
        painStarted = if (early) false else if (took) painStarted else null, helped = if (took) helped else null, deleted = deleted)

    FormPage(if (old == null) "Log an attack" else "Attack details", "Save attack",
        canSave = kind != null && start != null && timeProblem == null && !painMissing, changed = now != first,
        hint = timeProblem ?: if (kind == null) "Choose what happened to save."
            else if (start == null) "Say when it started. \"Not sure\" is fine." else "Say whether the pain had started when you took it.",
        onBack = { done(null) }, onSave = { vm.save(made()); done("Attack saved") }) {
        if (old == null) Quiet("Only the first two questions are needed now. You can add the rest when you feel better.", Modifier.padding(top = 6.dp))

        Question("What happened?") {
            PickOne(listOf(Kind.HEADACHE to "I have or had a headache", Kind.EARLY to "Only warning signs, and I took medicine"),
                kind, "What happened", columns = 1) { kind = it }
            if (early) Quiet("If a headache comes later, open this entry again and change it.", Modifier.padding(top = 8.dp))
        }
        Question(if (early) "When did you take it?" else "When did the pain start?") {
            if (old == null && day == vm.today()) {     // a clock dial is hard work with a migraine
                Grid(listOf(0 to "Just now", 1 to "1 hour ago", 3 to "3 hours ago"), 3) { (hours, label), m ->
                    val t = Instant.ofEpochMilli(opened - hours * 3_600_000L).atZone(vm.zone)
                    val on = startDay == "${t.toLocalDate()}" && startMin == t.hour * 60 + t.minute
                    Cell(label, on, "Started: $label", m) { setStart(t.toLocalDate(), if (on) null else t.hour * 60 + t.minute) }
                }
                Gap(8)
            }
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                DateTile(LocalDate.parse(startDay), Modifier.weight(1f).fillMaxHeight()) { setStart(it, startMin) }
                TimeTile(startMin, 12 * 60, Modifier.weight(1f).fillMaxHeight()) { m ->
                    // At 1 am, choosing 00:30 means tonight, which is already the next date.
                    val tonight = Instant.ofEpochMilli(opened).atZone(vm.zone).toLocalDate()
                    val d = LocalDate.parse(startDay)
                    setStart(if (old == null && d == day && day == vm.today() && m < DAY_ENDS_AT_HOUR * 60) tonight else d, m)
                }
            }
            Gap(8)
            Cell("Not sure of the time", unsure, null, Modifier.fillMaxWidth()) { unsure = !unsure; if (unsure) startMin = null }
        }
        if (kind == Kind.HEADACHE) {
            Question("How bad was it at its worst?") {
                Scale(1, 10, "mild", "worst", severity, "Pain", pain = true) { severity = it }
            }
            if ((severity ?: 0) >= 9) UrgentHelp()
            Question("Did you take medicine for it?") { YesNo(medicine, "Medicine") { medicine = it } }
        }
        if (took) {
            if (!early) Question("Had the pain started when you took it?") { YesNo(painStarted, "Pain had started") { painStarted = it } }
            Question("Which medicine?", "Optional") {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") })
            }
            Question("Did it help?") {
                PickOne(listOf("yes" to "Yes", "partly" to "Partly", "no" to "No"), helped, "Helped") { helped = it }
            }
        }
        if (kind == Kind.HEADACHE) {
            Question("Did you have an aura?", "Flashing lights, zigzags, blind spots, tingling or trouble speaking.") { YesNo(aura, "Aura") { aura = it } }
            Question("Is it over?", if (end == null) "If not, leave this and come back later." else null) {
                if (end == null) SecondButton("It's over") { end = maxOf(vm.now(), start ?: 0) }
                else {
                    Moment(vm, end!!) { end = it }
                    TextButton({ end = null }) { Text("Not over yet") }
                }
            }
        }
        if ((severity ?: 0) < 9 || kind != Kind.HEADACHE) UrgentHelp()
        if (old != null) TextButton({ askDelete = true }, Modifier.padding(top = 16.dp)) {
            Text("Delete this attack", color = MaterialTheme.colorScheme.error) }
    }
    if (askDelete) AlertDialog(onDismissRequest = { askDelete = false },
        title = { Text("Delete this attack?") }, text = { Text("It will disappear from your history and counts.") },
        confirmButton = { TextButton({ vm.save(old!!.copy(deleted = true)); done("Attack deleted") }) { Text("Delete") } },
        dismissButton = { TextButton({ askDelete = false }) { Text("Keep it") } })
}

/** Always on the form. It moves up, next to the pain scale, when the pain is 9 or 10. */
@Composable
private fun UrgentHelp() = Column(Modifier.padding(top = 28.dp)) {
    Group {
        Column(Modifier.padding(18.dp, 16.dp)) {
            Text("When to get urgent medical help", style = MaterialTheme.typography.titleMedium)
            Quiet("For a sudden, worst-ever headache, or one with weakness, confusion, trouble speaking that is new for you, fever or a stiff neck.",
                Modifier.padding(top = 4.dp))
        }
    }
}

/** A date and a time that together make one moment. */
@Composable
private fun Moment(vm: LogViewModel, at: Long, onChange: (Long) -> Unit) {
    val t = Instant.ofEpochMilli(at).atZone(vm.zone)
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        DateTile(t.toLocalDate(), Modifier.weight(1f).fillMaxHeight()) { onChange(t.with(it).toInstant().toEpochMilli()) }
        val m = t.hour * 60 + t.minute
        TimeTile(m, m, Modifier.weight(1f).fillMaxHeight()) { onChange(t.withHour(it / 60).withMinute(it % 60).toInstant().toEpochMilli()) }
    }
}
