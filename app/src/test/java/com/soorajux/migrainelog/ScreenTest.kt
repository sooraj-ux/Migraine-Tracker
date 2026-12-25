package com.soorajux.migrainelog

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.soorajux.migrainelog.data.Attack
import com.soorajux.migrainelog.data.Kind
import com.soorajux.migrainelog.data.LogDatabase
import com.soorajux.migrainelog.data.Settings
import com.soorajux.migrainelog.logic.DayStatus
import com.soorajux.migrainelog.logic.status
import com.soorajux.migrainelog.ui.App
import com.soorajux.migrainelog.ui.LogViewModel
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Uses the app the way a person would, on a pretend phone, and saves pictures of the screens. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-420dpi")
class ScreenTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: LogDatabase
    private lateinit var vm: LogViewModel
    private var clock = "2026-12-25T21:10:00"
    private val today = LocalDate.of(2026, 12, 25)

    @Before fun start() {
        db = Room.inMemoryDatabaseBuilder(context, LogDatabase::class.java).allowMainThreadQueries()
            .setQueryExecutor { it.run() }.setTransactionExecutor(Executors.newSingleThreadExecutor()).build()
        vm = LogViewModel(db.dao(), Settings(context), { Sample.at(clock) }, ZoneId.of(Sample.Z))
    }
    @After fun stop() = db.close()

    /** Lets the pretend phone do its waiting work, then looks again. */
    private fun waitFor(what: () -> Boolean) = ui.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idle(); what() }

    private fun fill() = runBlocking {
        Sample.checkIns.forEach { db.dao().add(it) }; Sample.sleep.forEach { db.dao().add(it) }
        Sample.attacks.forEach { db.dao().add(it) }; Sample.periods.forEach { db.dao().add(it) }
    }
    private fun open() {
        ui.setContent { App(vm) }
        waitFor { vm.log.value != null }
        ui.waitForIdle()
    }
    private fun tap(text: String) { ui.onNodeWithText(text).performScrollTo().performClick(); ui.waitForIdle() }
    private fun pick(label: String) { ui.onNodeWithContentDescription(label).performScrollTo().performClick(); ui.waitForIdle() }
    private fun saveForm(what: String) { ui.onNodeWithText("Save $what").performClick(); ui.waitForIdle() }
    private fun picture(name: String) = ui.onRoot().captureRoboImage("build/screens/$name.png")

    @Test fun oneTapDay() {
        open(); picture("1_today_empty")
        tap("No headache, no symptoms today")
        waitFor { vm.log.value!!.checkIns[today] != null }
        val c = vm.log.value!!.checkIns[today]!!
        assertTrue(c.quick); assertFalse(c.headache); assertEquals("", c.symptoms); assertNull(c.stress)
        ui.waitForIdle(); ui.onNodeWithText("No headache, no symptoms").assertExists()
    }

    @Test fun fullCheckIn() {
        open(); tap("Start check-in")
        ui.onNodeWithText("Save check-in").assertIsNotEnabled()              // nothing is answered for you
        pick("Headache: No"); ui.onNodeWithText("Save check-in").assertIsEnabled()
        pick("Stress: 6"); tap("Yawning"); tap("Thirst")
        picture("2_checkin")
        pick("More: Coffee or tea"); pick("More: Coffee or tea"); pick("None: Water")
        picture("2_checkin_lower"); saveForm("check-in")
        waitFor { vm.log.value!!.checkIns[today] != null }
        val c = vm.log.value!!.checkIns[today]!!
        assertEquals(6, c.stress); assertEquals("yawning thirst", c.symptoms); assertEquals(2, c.caffeine)
        assertEquals(0, c.water); assertNull(c.alcohol); assertNull(c.mood)                   // unanswered stays unanswered
    }

    @Test fun headacheOnCheckInLeadsToTheAttackForm() {
        open(); tap("Start check-in"); pick("Headache: Yes"); saveForm("check-in")
        ui.onNodeWithText("What happened?").assertExists()
    }

    @Test fun attackMustSayWhetherPainHadStarted() {
        open(); tap("Log an attack")
        ui.onNodeWithText("Save attack").assertIsNotEnabled()
        pick("What happened: I have or had a headache")
        ui.onNodeWithText("Save attack").assertIsNotEnabled(); picture("3_attack_start")     // no time is filled in for you
        pick("Started: 1 hour ago"); ui.onNodeWithText("Save attack").assertIsEnabled()
        pick("Pain: 6"); picture("3_attack")
        pick("Medicine: Yes"); ui.onNodeWithText("Save attack").assertIsNotEnabled()
        pick("Pain had started: Yes"); picture("3_attack_lower"); saveForm("attack")
        waitFor { vm.log.value!!.attacks.isNotEmpty() }
        val a = vm.log.value!!.attacks.single()
        assertEquals(Kind.HEADACHE, a.kind); assertEquals(6, a.severity); assertEquals(true, a.painStarted)
        assertEquals(Sample.at("2026-12-25T20:10:00"), a.startAt); assertTrue(a.startKnown)
        assertEquals(DayStatus.HEADACHE, vm.log.value!!.status(today, vm.zone))
    }

    @Test fun changingAnEntryKeepsTheOldVersion() {
        fill(); open()
        tap("Medicine before any pain")
        pick("What happened: I have or had a headache"); saveForm("attack")
        waitFor { vm.log.value!!.attacks.first().kind == Kind.HEADACHE }
        val all = runBlocking { db.dao().attacks().first() }.filter { it.uid == "a3" }
        assertEquals(listOf(Kind.EARLY, Kind.HEADACHE), all.map { it.kind })
        assertEquals(false, all.last().painStarted)                 // still: taken before the pain
    }

    @Test fun historyShowsUnknownDaysAsNotLogged() {
        fill(); vm.changeTrackPeriods(true); open(); picture("4_today_filled")
        ui.onNodeWithText("History").performClick(); ui.waitForIdle()
        ui.onNode(hasContentDescription("Saturday 19 December: Not logged")).assertExists()
        ui.onNode(hasContentDescription("Wednesday 23 December: Logged, no headache, period started")).assertExists()
        pick("Tuesday 22 December: Headache"); picture("5_history")
        tap("Check-in"); ui.onNodeWithText("Cancel").performClick(); ui.waitForIdle()
        ui.onNodeWithText("Tuesday 22 December").assertExists()     // still on the chosen day
        ui.onNodeWithText("Settings").performClick(); ui.waitForIdle(); picture("6_settings")
    }

    @Test fun leavingAChangedFormAsksFirst() {
        open(); tap("Log an attack"); pick("What happened: I have or had a headache")
        ui.onNodeWithText("Cancel").performClick(); ui.waitForIdle()
        ui.onNodeWithText("Leave without saving?").assertExists()
        ui.onNodeWithText("Keep editing").performClick(); ui.waitForIdle()
        tap("Not sure of the time"); ui.onNodeWithText("Save attack").assertIsEnabled()     // the first answer is still there
        saveForm("attack"); waitFor { vm.log.value!!.attacks.isNotEmpty() }
        assertFalse(vm.log.value!!.attacks.single().startKnown)
        assertEquals(DayStatus.HEADACHE, vm.log.value!!.status(today, vm.zone))
        ui.waitForIdle(); ui.onNodeWithText("Time not known. No end logged.").assertExists()
    }

    private fun attack(id: String, start: String) = runBlocking {
        db.dao().add(Attack(uid = id, enteredAt = Sample.at(start), zone = Sample.Z, kind = Kind.HEADACHE, startAt = Sample.at(start))) }

    @Test fun aLongAttackStaysOneAttack() {
        attack("long", "2026-12-24T15:00:00"); open(); tap("Start check-in"); pick("Headache: Yes")
        ui.onNodeWithText("Save check-in").assertIsNotEnabled(); picture("2_same_attack")
        pick("Attack: Same attack"); saveForm("check-in")
        waitFor { vm.log.value!!.checkIns[today] != null }
        assertEquals(true, vm.log.value!!.checkIns[today]!!.sameAttack)
        ui.waitForIdle(); ui.onNodeWithText("Log an attack").assertExists()     // back on Today, no second form
        assertEquals(1, vm.log.value!!.attacks.size)
        assertEquals(DayStatus.HEADACHE, vm.log.value!!.status(today, vm.zone))
    }

    @Test fun aNewAttackAfterAnOpenOneGetsItsOwnForm() {
        attack("long", "2026-12-24T15:00:00"); open(); tap("Start check-in"); pick("Headache: Yes")
        pick("Attack: A new one"); saveForm("check-in"); ui.onNodeWithText("What happened?").assertExists()
    }

    @Test fun aMisTapCanBeUndone() {
        open(); tap("No headache, no symptoms today")
        waitFor { vm.log.value!!.checkIns[today] != null }
        ui.waitForIdle(); picture("4_undo"); ui.onNodeWithText("Undo").performClick()
        waitFor { vm.log.value!!.checkIns[today] == null }
        assertEquals(DayStatus.NOT_LOGGED, vm.log.value!!.status(today, vm.zone))
        assertEquals(0, runBlocking { db.dao().countCheckIns("$today") })       // so the reminder still comes
        assertEquals(2, runBlocking { db.dao().checkIns().first() }.size)       // nothing was erased
        ui.waitForIdle(); ui.onNodeWithText("Start check-in").assertExists()
    }

    @Test fun aCheckInCanBeRemovedLater() {
        fill(); open(); ui.onNodeWithText("History").performClick(); ui.waitForIdle()
        pick("Thursday 24 December: Logged, no headache"); tap("Check-in"); tap("Remove this check-in")
        ui.onNodeWithText("Remove").performClick()
        waitFor { vm.log.value!!.checkIns[today.minusDays(1)] == null }
    }

    @Test fun anAttackAfterMidnightBelongsToTheEvening() {
        clock = "2026-12-26T01:30:00"; open(); tap("Log an attack")
        pick("What happened: I have or had a headache"); pick("Started: Just now"); saveForm("attack")
        waitFor { vm.log.value!!.attacks.isNotEmpty() }
        assertEquals(Sample.at("2026-12-26T01:30:00"), vm.log.value!!.attacks.single().startAt)     // the real time
        assertEquals(DayStatus.HEADACHE, vm.log.value!!.status(today, vm.zone))
        ui.waitForIdle(); ui.onNodeWithText("No headache, no symptoms today").assertDoesNotExist()
        picture("4_after_midnight")
    }

    @Test fun sleepForm() {
        fill(); open(); ui.onNodeWithText("History").performClick(); ui.waitForIdle()
        pick("Tuesday 22 December: Headache"); ui.onNodeWithText("Days logged").performScrollTo(); picture("5_history_lower")
        tap("Sleep the night before"); picture("8_sleep")
    }

    /** Small phone, largest usual text size: nothing may be cut off or out of reach. */
    @Test @Config(qualifiers = "w320dp-h640dp-320dpi") fun smallPhoneLargeText() {
        RuntimeEnvironment.setFontScale(1.5f); fill(); open(); picture("9_small_today")
        tap("Start check-in"); picture("9_small_checkin"); pick("Stress: 6"); picture("9_small_stress")
        pick("More: Water"); picture("9_small_food")
        ui.onNodeWithText("Cancel").performClick(); ui.waitForIdle(); ui.onNodeWithText("Leave").performClick(); ui.waitForIdle()
        ui.onNodeWithText("History").performClick(); ui.waitForIdle(); picture("9_small_history")
        ui.onNodeWithText("Today").performClick(); ui.waitForIdle()
        tap("Log an attack"); pick("What happened: I have or had a headache"); pick("Pain: 9"); picture("9_small_attack")
        ui.onNodeWithText("When to get urgent medical help").performScrollTo(); picture("9_small_urgent")
    }

    @Test @Config(qualifiers = "w411dp-h914dp-night-420dpi") fun darkScreens() {
        fill(); open(); picture("7_dark_today")
        ui.onNodeWithText("History").performClick(); ui.waitForIdle(); picture("7_dark_history")
    }
}
