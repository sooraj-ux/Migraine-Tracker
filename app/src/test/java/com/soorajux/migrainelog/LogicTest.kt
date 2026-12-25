package com.soorajux.migrainelog

import com.soorajux.migrainelog.data.Attack
import com.soorajux.migrainelog.data.CheckIn
import com.soorajux.migrainelog.data.Kind
import com.soorajux.migrainelog.data.Period
import com.soorajux.migrainelog.data.Sleep
import com.soorajux.migrainelog.logic.DayStatus
import com.soorajux.migrainelog.logic.attacksCsv
import com.soorajux.migrainelog.logic.checkInDay
import com.soorajux.migrainelog.logic.checkInsCsv
import com.soorajux.migrainelog.logic.counts
import com.soorajux.migrainelog.logic.newestVersions
import com.soorajux.migrainelog.logic.periodsCsv
import com.soorajux.migrainelog.logic.sleepCsv
import com.soorajux.migrainelog.logic.status
import com.soorajux.migrainelog.logic.stillOpen
import com.soorajux.migrainelog.reminder.waitUntil
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** The same made-up days as in resources/sample_export, which the Python tests read too. */
object Sample {
    const val Z = "Asia/Kolkata"
    fun at(s: String) = OffsetDateTime.parse("$s+05:30").toInstant().toEpochMilli()
    val checkIns = listOf(
        CheckIn(1, "2026-12-20", at("2026-12-20T21:30:00"), Z, false, false, 7, 3, "yawning thirst", 2, 1, false, 6),
        CheckIn(2, "2026-12-21", at("2026-12-22T01:15:00"), Z, false, false, 3, 4, "", 1, 0, false, null),
        CheckIn(3, "2026-12-21", at("2026-12-22T20:00:00"), Z, false, false, 3, 4, "yawning neck mood", 1, 0, false, null),
        CheckIn(4, "2026-12-22", at("2026-12-22T22:00:00"), Z, false, true, 5),
        CheckIn(5, "2026-12-23", at("2026-12-24T10:00:00"), Z, false, false, 2, 5, "", 1, 0, false, 8),
        CheckIn(6, "2026-12-24", at("2026-12-24T21:00:00"), Z, true, false, symptoms = ""),
    )
    val sleep = listOf(
        Sleep(1, "2026-12-20", at("2026-12-20T08:00:00"), Z, 23 * 60 + 30, 6 * 60 + 45, 2),
        Sleep(2, "2026-12-21", at("2026-12-21T08:10:00"), Z, 15, 7 * 60, 0),
    )
    private val a1 = Attack(1, "a1", at("2026-12-22T09:30:00"), Z, Kind.HEADACHE, at("2026-12-22T09:00:00"))
    private val a2 = Attack(3, "a2", at("2026-12-20T12:00:00"), Z, Kind.HEADACHE, at("2026-12-20T11:00:00"), severity = 3)
    val attacks = listOf(
        a1,
        a1.copy(id = 2, enteredAt = at("2026-12-22T18:00:00"), endAt = at("2026-12-22T17:00:00"), severity = 7, aura = false,
            medicine = true, medicineName = "Sumatriptan, 50 mg", painStarted = true, helped = "partly"),
        a2, a2.copy(id = 4, enteredAt = at("2026-12-20T12:05:00"), deleted = true),
        Attack(5, "a3", at("2026-12-25T18:10:00"), Z, Kind.EARLY, at("2026-12-25T18:00:00"), medicine = true,
            painStarted = false, helped = "yes"),
    )
    val periods = listOf(
        Period(1, "2026-12-23", at("2026-12-23T20:00:00"), Z),
        Period(2, "2026-12-24", at("2026-12-24T20:00:00"), Z),
        Period(3, "2026-12-24", at("2026-12-24T20:01:00"), Z, deleted = true),
    )
    val log = newestVersions(checkIns, sleep, attacks, periods)
}

class LogicTest {
    private val zone = ZoneId.of(Sample.Z)
    private fun day(d: Int) = LocalDate.of(2026, 12, d)
    private fun file(name: String) = javaClass.getResource("/sample_export/$name")!!.readText()

    @Test fun exportMatchesTheSampleFilesPythonReads() {
        assertEquals(file("checkins.csv"), checkInsCsv(Sample.checkIns))
        assertEquals(file("sleep.csv"), sleepCsv(Sample.sleep))
        assertEquals(file("attacks.csv"), attacksCsv(Sample.attacks))
        assertEquals(file("periods.csv"), periodsCsv(Sample.periods))
    }

    @Test fun lateNightBelongsToTheEveningBefore() {
        assertEquals(day(24), checkInDay(Sample.at("2026-12-25T03:59:00"), zone))
        assertEquals(day(25), checkInDay(Sample.at("2026-12-25T04:00:00"), zone))
    }

    @Test fun aDayWithNoEntryIsUnknownNotHeadacheFree() {
        assertEquals(DayStatus.NOT_LOGGED, Sample.log.status(day(19), zone))
        assertEquals(DayStatus.CLEAR, Sample.log.status(day(24), zone))
        assertEquals(DayStatus.HEADACHE, Sample.log.status(day(22), zone))
        assertEquals(DayStatus.TREATED_EARLY, Sample.log.status(day(25), zone))
    }

    @Test fun newestVersionWinsAndDeletedOnesAreGone() {
        assertEquals("yawning neck mood", Sample.log.checkIns[day(21)]!!.symptoms)
        assertEquals(listOf("a3", "a1"), Sample.log.attacks.map { it.uid })
        assertEquals(7, Sample.log.attacks.last().severity)
        assertEquals(setOf(day(23)), Sample.log.periods)
        assertEquals(DayStatus.CLEAR, Sample.log.status(day(20), zone))   // its attack was deleted
    }

    @Test fun counting() {
        val c = Sample.log.counts(day(16), day(25), zone)
        assertEquals(10, c.days); assertEquals(6, c.logged); assertEquals(1, c.headache); assertEquals(2, c.medicine)
    }

    @Test fun anAttackOverMidnightCoversBothDays() {
        val a = Sample.attacks[1].copy(uid = "x", startAt = Sample.at("2026-12-10T22:00:00"), endAt = Sample.at("2026-12-11T06:00:00"))
        val log = newestVersions(emptyList(), emptyList(), listOf(a), emptyList())
        assertEquals(2, log.counts(day(9), day(12), zone).headache)
        assertEquals(1, log.counts(day(9), day(12), zone).medicine)
    }

    @Test fun sleepAcrossMidnight() {
        assertEquals(7.25, Sample.sleep[0].hours, 1e-9); assertEquals(6.75, Sample.sleep[1].hours, 1e-9)
    }

    @Test fun reminderWaitsForTheNextEvening() {
        val now = ZonedDateTime.of(2026, 12, 25, 20, 30, 0, 0, zone)
        assertEquals(30, waitUntil(now, 21 * 60).toMinutes())
        assertEquals(24 * 60, waitUntil(now.withHour(21).withMinute(0), 21 * 60).toMinutes())
    }

    @Test fun attacksWithoutAnEndStayOnTodayForThreeDays() {
        val a = Sample.attacks[0].copy(uid = "open", startAt = Sample.at("2026-12-22T09:00:00"), endAt = null)
        val log = newestVersions(emptyList(), emptyList(), listOf(a), emptyList())
        assertEquals(1, log.stillOpen(Sample.at("2026-12-25T21:00:00"), zone).size)
        assertEquals(0, log.stillOpen(Sample.at("2026-12-26T09:00:00"), zone).size)
        assertEquals(0, Sample.log.stillOpen(Sample.at("2026-12-23T09:00:00"), zone).size)   // it ended
    }

    @Test fun anAttackAfterMidnightIsShownUnderTheEveningBefore() {
        val a = Sample.attacks[0].copy(uid = "night", startAt = Sample.at("2026-12-27T01:30:00"), endAt = null)
        val log = newestVersions(emptyList(), emptyList(), listOf(a), emptyList())
        assertEquals(DayStatus.HEADACHE, log.status(day(26), zone))
        assertEquals(DayStatus.NOT_LOGGED, log.status(day(27), zone))
    }
}
