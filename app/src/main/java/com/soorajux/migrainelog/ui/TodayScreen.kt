package com.soorajux.migrainelog.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.soorajux.migrainelog.data.Kind
import com.soorajux.migrainelog.logic.Log
import com.soorajux.migrainelog.logic.attacksOn
import com.soorajux.migrainelog.logic.counts
import java.time.LocalDate

@Composable
fun TodayScreen(vm: LogViewModel, log: Log, inner: PaddingValues, goSettings: () -> Unit, open: (String) -> Unit) = Page(inner) {
    val day = vm.today()
    val attacks = log.attacksOn(day, vm.zone)
    PageTitle(day.pretty())

    // An attack comes first: someone in pain should not have to look for the button.
    Button({ open("newattack:$day") }, Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
        Text("Log an attack", style = MaterialTheme.typography.titleMedium)
    }
    for (a in attacks) OutlinedButton({ open("attack:${a.uid}") }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(if (a.kind == Kind.HEADACHE) "Today's attack: add or change details" else "Early medicine today: did pain follow?")
    }

    Panel {
        val c = log.checkIns[day]
        Text("Evening check-in", style = MaterialTheme.typography.titleMedium)
        if (c == null) {
            Quiet("Best done in the evening, once the day is nearly over.")
            Button({ open("checkin:$day") }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Start check-in") }
            if (attacks.isEmpty()) OutlinedButton({ vm.saveFine(day) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text("No headache, no symptoms today")
            }
        } else {
            Quiet(if (c.quick) "Logged: no headache and no symptoms." else if (c.headache) "Logged, with a headache." else "Logged, no headache.")
            TextButton({ open("checkin:$day") }) { Text(if (c.quick) "Add more detail" else "Change") }
        }
    }

    Panel {
        val s = log.sleep[day]
        Text("Last night's sleep", style = MaterialTheme.typography.titleMedium)
        if (s == null) OutlinedButton({ open("sleep:$day") }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Add sleep") }
        else {
            Quiet("%.1f hours, woke up %d %s.".format(s.hours, s.awakenings, if (s.awakenings == 1) "time" else "times"))
            TextButton({ open("sleep:$day") }) { Text("Change") }
        }
    }

    val month = log.counts(day.minusDays(29), day, vm.zone)
    if (month.logged > 0) Panel {
        Text("Last 30 days", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Quiet("Days logged"); Text("${month.logged}")
        }
        Quiet("Missing a day is fine. It simply counts as unknown.")
    }
    DoctorNotes(month.headache, month.medicine)
    if (!vm.reminderOn) TextButton(goSettings) { Text("Set an evening reminder") }
}

/** Two gentle notes, based only on what was logged. Limits: ICHD-3 (10 medicine days, 15 headache days a month). */
@Composable
fun DoctorNotes(headacheDays: Int, medicineDays: Int) {
    if (medicineDays >= 8) Panel {
        Text("You took headache medicine on $medicineDays of the last 30 days",
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
        Text("Using some headache medicines on 10 or more days a month can itself cause headaches. A doctor or pharmacist can check yours.")
    }
    if (headacheDays >= 15) Panel {
        Text("Headaches on $headacheDays of the last 30 days",
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
        Text("With headaches this often, it's worth seeing a doctor. You can show them your History.")
    }
}

/** Simple drawn icons for the bottom bar. */
@Composable
fun TabMark(key: String) {
    val c = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val line = Stroke(2.dp.toPx())
        val w = size.width
        when (key) {
            "today" -> { drawCircle(c, w * .24f, style = line); drawLine(c, Offset(w * .1f, w * .9f), Offset(w * .9f, w * .9f), 2.dp.toPx()) }
            "history" -> for (i in 0..2) for (j in 0..2) drawRect(c, Offset(w * (.12f + .28f * i), w * (.12f + .28f * j)), Size(w * .2f, w * .2f))
            else -> for (i in 0..2) {
                val y = w * (.22f + .28f * i)
                drawLine(c, Offset(w * .1f, y), Offset(w * .9f, y), 2.dp.toPx())
                drawCircle(c, w * .1f, Offset(w * (.3f + .2f * i), y))
            }
        }
    }
}
