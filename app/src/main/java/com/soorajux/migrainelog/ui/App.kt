package com.soorajux.migrainelog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate

/*
 * One screen at a time. `place` is a short text such as "today" or
 * "checkin:2026-12-25", so Android can remember it when the phone is turned.
 */
@Composable
fun App(vm: LogViewModel) = LogTheme {
    var tab by rememberSaveable { mutableStateOf("today") }
    var place by rememberSaveable { mutableStateOf("today") }
    val saved by vm.log.collectAsStateWithLifecycle()
    val log = saved
    val home = { place = tab }
    BackHandler(place != "today") { if (place == tab) { tab = "today"; place = "today" } else place = tab }

    Surface(color = MaterialTheme.colorScheme.background) {
        if (log == null) return@Surface
        val what = place.substringBefore(":")
        val which = place.substringAfter(":", "")
        when (what) {
            "checkin" -> CheckInScreen(vm, log, LocalDate.parse(which), home) { place = "newattack:$which" }
            "sleep" -> SleepScreen(vm, log, LocalDate.parse(which), home)
            "newattack" -> LogTheme(dim = true) { Surface { AttackScreen(vm, null, LocalDate.parse(which), home) } }
            "attack" -> LogTheme(dim = true) {
                Surface { AttackScreen(vm, log.attacks.find { it.uid == which }, vm.today(), home) }
            }
            else -> Scaffold(bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    for ((key, label) in listOf("today" to "Today", "history" to "History", "settings" to "Settings"))
                        NavigationBarItem(selected = tab == key, onClick = { tab = key; place = key },
                            icon = { TabMark(key) }, label = { Text(label) })
                }
            }) { inner ->
                when (tab) {
                    "history" -> HistoryScreen(vm, log, inner) { place = it }
                    "settings" -> SettingsScreen(vm, inner)
                    else -> TodayScreen(vm, log, inner, goSettings = { tab = "settings"; place = "settings" }) { place = it }
                }
            }
        }
    }
}
