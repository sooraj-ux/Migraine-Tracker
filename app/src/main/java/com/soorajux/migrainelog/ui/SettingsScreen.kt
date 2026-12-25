package com.soorajux.migrainelog.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.soorajux.migrainelog.reminder.Reminder
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: LogViewModel, inner: PaddingValues) = Page(inner) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var reminderHelp by remember { mutableStateOf<String?>(null) }
    var askDelete by remember { mutableStateOf(false) }

    fun turnOn(minutes: Int) { vm.changeReminder(true, minutes); Reminder.schedule(context, minutes) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) turnOn(vm.reminderMinutes)
        else reminderHelp = "Reminders need permission. Turn on notifications for Migraine Log in your phone's settings, then try again."
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { place ->
        if (place != null) scope.launch {
            message = try {
                vm.export(context.contentResolver.openOutputStream(place)!!)
                "Exported."
            } catch (e: Exception) { "The export didn't work. Try saving to a different folder." }
        }
    }

    PageTitle("Settings")
    Gap(20)
    Group {
        SwitchRow("Evening reminder", "Silent, and only if you haven't checked in yet.", vm.reminderOn) { on ->
            reminderHelp = null
            when {
                !on -> { vm.changeReminder(false, vm.reminderMinutes); Reminder.cancel(context) }
                Build.VERSION.SDK_INT >= 33 -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> turnOn(vm.reminderMinutes)
            }
        }
        if (vm.reminderOn) TimeTile(vm.reminderMinutes, vm.reminderMinutes,
            Modifier.fillMaxWidth().padding(18.dp, 0.dp, 18.dp, 18.dp), "Remind me at") { turnOn(it) }
        reminderHelp?.let { Text(it, Modifier.padding(18.dp, 0.dp, 18.dp, 16.dp), color = MaterialTheme.colorScheme.error) }
        Divide()
        SwitchRow("Track periods", "Adds a switch to each day in History.", vm.trackPeriods) { vm.changeTrackPeriods(it) }
    }

    SectionTitle("Your data", Modifier.padding(top = 32.dp, bottom = 6.dp))
    Text("Everything stays on this phone. The app has no internet access, so it can't send anything.")
    Gap(8)
    Text("If you lose the phone or remove the app, your log is lost too. Export it now and then.")
    Gap(16)
    MainButton("Export my data") { export.launch("migraine-log-${vm.today()}.zip") }
    message?.let { Text(it, Modifier.padding(top = 10.dp)) }
    TextButton({ askDelete = true }, Modifier.padding(top = 4.dp), contentPadding = PaddingValues(0.dp, 12.dp)) {
        Text("Delete all my data", color = MaterialTheme.colorScheme.error) }

    SectionTitle("About", Modifier.padding(top = 24.dp, bottom = 6.dp))
    Text("This app keeps a diary. It doesn't diagnose or predict anything, and it doesn't replace a doctor.")
    Quiet("Letters: Atkinson Hyperlegible Next, under the SIL Open Font License.", Modifier.padding(top = 8.dp))

    if (askDelete) AlertDialog(onDismissRequest = { askDelete = false }, title = { Text("Delete all your data?") },
        text = { Text("Every entry on this phone will be removed. This can't be undone.") },
        confirmButton = { TextButton({ vm.deleteEverything(); askDelete = false; message = "All data deleted." }) { Text("Delete everything") } },
        dismissButton = { TextButton({ askDelete = false }) { Text("Cancel") } })
}
