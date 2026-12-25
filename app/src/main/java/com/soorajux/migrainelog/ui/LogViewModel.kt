package com.soorajux.migrainelog.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soorajux.migrainelog.data.Attack
import com.soorajux.migrainelog.data.CheckIn
import com.soorajux.migrainelog.data.LogDao
import com.soorajux.migrainelog.data.Period
import com.soorajux.migrainelog.data.Settings
import com.soorajux.migrainelog.data.Sleep
import com.soorajux.migrainelog.logic.Log
import com.soorajux.migrainelog.logic.checkInDay
import com.soorajux.migrainelog.logic.newestVersions
import com.soorajux.migrainelog.logic.writeZip
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sits between the screens and the database: screens ask it to save, it stamps the time. */
class LogViewModel(
    private val dao: LogDao,
    private val settings: Settings,
    val now: () -> Long = System::currentTimeMillis,
    val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    /** null until the first read from disk has finished. */
    val log = combine(dao.checkIns(), dao.sleep(), dao.attacks(), dao.periods()) { c, s, a, p -> newestVersions(c, s, a, p) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null as Log?)

    var trackPeriods by mutableStateOf(settings.trackPeriods); private set
    var reminderOn by mutableStateOf(settings.reminderOn); private set
    var reminderMinutes by mutableStateOf(settings.reminderMinutes); private set

    fun today(): LocalDate = checkInDay(now(), zone)

    private fun save(block: suspend () -> Unit) { viewModelScope.launch { block() } }

    fun saveFine(day: LocalDate) = save {
        dao.add(CheckIn(day = "$day", enteredAt = now(), zone = zone.id, quick = true, headache = false, symptoms = ""))
    }
    /** Takes a check-in back. The old rows stay in the export; the day shows as not logged. */
    fun removeCheckIn(day: LocalDate) = save {
        dao.checkIns().first().lastOrNull { it.day == "$day" }?.let {
            dao.add(it.copy(id = 0, enteredAt = now(), zone = zone.id, deleted = true)) }
    }
    fun save(x: CheckIn) = save { dao.add(x.copy(id = 0, enteredAt = now(), zone = zone.id)) }
    fun save(x: Sleep) = save { dao.add(x.copy(id = 0, enteredAt = now(), zone = zone.id)) }
    fun save(x: Attack) = save { dao.add(x.copy(id = 0, enteredAt = now(), zone = zone.id)) }
    fun setPeriodStart(day: LocalDate, on: Boolean) = save {
        dao.add(Period(day = "$day", enteredAt = now(), zone = zone.id, deleted = !on))
    }
    fun deleteEverything() = save { dao.deleteEverything() }

    fun changeTrackPeriods(on: Boolean) { settings.trackPeriods = on; trackPeriods = on }
    fun changeReminder(on: Boolean, minutes: Int) {
        settings.reminderOn = on; settings.reminderMinutes = minutes
        reminderOn = on; reminderMinutes = minutes
    }

    suspend fun export(out: OutputStream) = withContext(Dispatchers.IO) {
        writeZip(out, dao.checkIns().first(), dao.sleep().first(), dao.attacks().first(), dao.periods().first())
    }
}
