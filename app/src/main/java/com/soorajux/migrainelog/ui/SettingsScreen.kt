package com.soorajux.migrainelog.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
    var askDelete by remember { mutableStateOf(false) }

    fun turnOn(minutes: Int) { vm.changeReminder(true, minutes); Reminder.schedule(context, minutes) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) turnOn(vm.reminderMinutes)
        else message = "Reminders need permission. Turn on notifications for Migraine Log in your phone's settings, then try again."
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
    Panel {
        Choice("Evening reminder", vm.reminderOn) { on ->
            when {
                !on -> { vm.changeReminder(false, vm.reminderMinutes); Reminder.cancel(context) }
                Build.VERSION.SDK_INT >= 33 -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> turnOn(vm.reminderMinutes)
            }
        }
        Quiet("Silent, and only if you haven't checked in yet.")
        if (vm.reminderOn) TimeButton(vm.reminderMinutes, "", vm.reminderMinutes) { turnOn(it) }
    }
    Panel {
        Choice("Track periods", vm.trackPeriods) { vm.changeTrackPeriods(it) }
        Quiet("Adds a switch to each day in History.")
    }
    Panel {
        Text("Your data", style = MaterialTheme.typography.titleMedium)
        Quiet("Everything stays on this phone. The app has no internet access, so it can't send anything. If you lose the phone or remove the app, your log is lost too, so export it now and then.")
        OutlinedButton({ export.launch("migraine-log-${vm.today()}.zip") }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Export my data") }
        TextButton({ askDelete = true }) { Text("Delete all my data", color = MaterialTheme.colorScheme.error) }
    }
    message?.let { Text(it) }
    Quiet("This app keeps a diary. It doesn't diagnose or predict anything, and it doesn't replace a doctor.")

    if (askDelete) AlertDialog(onDismissRequest = { askDelete = false }, title = { Text("Delete all your data?") },
        text = { Text("Every entry on this phone will be removed. This can't be undone.") },
        confirmButton = { TextButton({ vm.deleteEverything(); askDelete = false; message = "All data deleted." }) { Text("Delete everything") } },
        dismissButton = { TextButton({ askDelete = false }) { Text("Cancel") } })
}

@Composable
private fun Choice(text: String, on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium); Switch(on, change)
    }
