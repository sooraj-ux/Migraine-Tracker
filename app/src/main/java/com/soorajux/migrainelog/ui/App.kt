package com.soorajux.migrainelog.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate

/*
 * One screen at a time. `place` is a short text such as "today" or
 * "checkin:2026-12-25", so Android can remember it when the phone is turned.
 */
@Composable
fun App(vm: LogViewModel) {
    var place by rememberSaveable { mutableStateOf("today") }
    val attackForm = place.startsWith("attack:") || place.startsWith("newattack:")
    LogTheme(dim = attackForm || isSystemInDarkTheme()) { Places(vm, place) { place = it } }
}

@Composable
private fun Places(vm: LogViewModel, place: String, go: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf("today") }
    val saved by vm.log.collectAsStateWithLifecycle()
    val log = saved
    var news by remember { mutableStateOf<String?>(null) }      // a short "Check-in saved" at the bottom
    var undo by remember { mutableStateOf<(() -> Unit)?>(null) }
    val home = { what: String? -> news = what; undo = null; go(tab) }
    val kept = rememberSaveableStateHolder()     // remembers the chosen day while a form is open
    BackHandler(place != "today") { if (place == tab) tab = "today"; go(tab) }

    Surface(color = MaterialTheme.colorScheme.background) {
        if (log == null) return@Surface
        val what = place.substringBefore(":")
        val which = place.substringAfter(":", "")
        when (what) {
            "checkin" -> CheckInScreen(vm, log, LocalDate.parse(which), home) { go("newattack:$which") }
            "sleep" -> SleepScreen(vm, log, LocalDate.parse(which), home)
            "newattack" -> AttackScreen(vm, null, LocalDate.parse(which), home)
            "attack" -> AttackScreen(vm, log.attacks.find { it.uid == which }, vm.today(), home)
            else -> {
                val bar = remember { SnackbarHostState() }
                LaunchedEffect(news) {
                    val text = news ?: return@LaunchedEffect
                    val back = undo
                    val tapped = if (back == null) bar.showSnackbar(text)
                        else bar.showSnackbar(text, "Undo", duration = SnackbarDuration.Long)
                    if (tapped == SnackbarResult.ActionPerformed) back?.invoke()
                    news = null
                }
                Scaffold(snackbarHost = { SnackbarHost(bar) }, bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        for ((key, label) in listOf("today" to "Today", "history" to "History", "settings" to "Settings"))
                            NavigationBarItem(selected = tab == key, onClick = { tab = key; go(key) },
                                icon = { TabMark(key, Modifier.size(24.dp)) }, label = { Text(label) })
                    }
                }) { inner ->
                    kept.SaveableStateProvider(tab) {
                        when (tab) {
                            "history" -> HistoryScreen(vm, log, inner, go)
                            "settings" -> SettingsScreen(vm, inner)
                            else -> TodayScreen(vm, log, inner, goTab = { tab = it; go(it) }, tell = { text, back -> undo = back; news = text }, open = go)
                        }
                    }
                }
            }
        }
    }
}
