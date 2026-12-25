package com.soorajux.migrainelog.logic

import com.soorajux.migrainelog.data.Attack
import com.soorajux.migrainelog.data.CheckIn
import com.soorajux.migrainelog.data.Kind
import com.soorajux.migrainelog.data.Period
import com.soorajux.migrainelog.data.Sleep
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/* Plain rules about days, with no Android in them, so they are easy to test. */

/** Before 4 am still belongs to the evening before: a 1:30 am check-in is about "yesterday". */
const val DAY_ENDS_AT_HOUR = 4

fun checkInDay(now: Long, zone: ZoneId): LocalDate {
    val t = Instant.ofEpochMilli(now).atZone(zone)
    return if (t.hour < DAY_ENDS_AT_HOUR) t.toLocalDate().minusDays(1) else t.toLocalDate()
}

fun dateOf(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

/** The newest version of everything, ready for the screens. */
data class Log(
    val checkIns: Map<LocalDate, CheckIn> = emptyMap(),
    val sleep: Map<LocalDate, Sleep> = emptyMap(),
    val attacks: List<Attack> = emptyList(),       // newest first, deleted ones left out
    val periods: Set<LocalDate> = emptySet(),
)

fun newestVersions(c: List<CheckIn>, s: List<Sleep>, a: List<Attack>, p: List<Period>) = Log(
    // Lists arrive oldest first and a later key replaces an earlier one, like dict() in Python.
    checkIns = c.associateBy { LocalDate.parse(it.day) },
    sleep = s.associateBy { LocalDate.parse(it.day) },
    attacks = a.associateBy { it.uid }.values.filter { !it.deleted }.sortedByDescending { it.startAt },
    periods = p.associateBy { it.day }.values.filter { !it.deleted }.map { LocalDate.parse(it.day) }.toSet(),
)

enum class DayStatus { HEADACHE, TREATED_EARLY, CLEAR, NOT_LOGGED }

private fun Attack.covers(day: LocalDate, zone: ZoneId): Boolean {
    val first = dateOf(startAt, zone)
    val last = endAt?.let { dateOf(it, zone) } ?: first
    return day in first..last
}

fun Log.attacksOn(day: LocalDate, zone: ZoneId) = attacks.filter { it.covers(day, zone) }

/** Headaches from the last 3 days with no end time yet. Today asks about them, so they aren't forgotten. */
fun Log.stillOpen(now: Long, zone: ZoneId) = attacks.filter {
    it.kind == Kind.HEADACHE && it.endAt == null && dateOf(it.startAt, zone) >= dateOf(now, zone).minusDays(3)
}

/** A day with nothing entered is NOT_LOGGED. It is never assumed to be headache-free. */
fun Log.status(day: LocalDate, zone: ZoneId): DayStatus {
    val here = attacksOn(day, zone)
    return when {
        here.any { it.kind == Kind.HEADACHE } || checkIns[day]?.headache == true -> DayStatus.HEADACHE
        here.isNotEmpty() -> DayStatus.TREATED_EARLY
        checkIns[day] != null -> DayStatus.CLEAR
        else -> DayStatus.NOT_LOGGED
    }
}

data class Counts(val days: Int, val logged: Int, val headache: Int, val medicine: Int)

fun Log.counts(from: LocalDate, to: LocalDate, zone: ZoneId): Counts {
    val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
    val status = days.map { status(it, zone) }
    val medicineDays = attacks.filter { it.medicine }.map { dateOf(it.startAt, zone) }.toSet()
    return Counts(
        days = days.size,
        logged = status.count { it != DayStatus.NOT_LOGGED },
        headache = status.count { it == DayStatus.HEADACHE },
        medicine = days.count { it in medicineDays },
    )
}
