package com.soorajux.migrainelog.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/*
 * What the phone stores. Think of each class as a Python dataclass, and of Room (the
 * @Entity part) as the thing that saves a list of them in a file.
 *
 * GOLDEN RULE: rows are only ever ADDED. Changing an entry adds a new row with a new
 * enteredAt; the newest row wins on screen, the old one stays. That way the export
 * can always answer "what did we know at the evening cutoff?", which the model needs.
 */

/** One evening check-in. `day` is the day it is about, e.g. "2026-12-25". null = not answered. */
@Entity(tableName = "checkins")
data class CheckIn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    val enteredAt: Long,             // milliseconds since 1970, from the phone's clock
    val zone: String,                // e.g. "Asia/Kolkata"
    val quick: Boolean,              // made with the one-tap "all fine" button
    val headache: Boolean,
    val stress: Int? = null,         // 0-10
    val mood: Int? = null,           // 1 low ... 5 good
    val symptoms: String? = null,    // e.g. "yawning thirst"; "" = asked, none
    val caffeine: Int? = null,       // cups
    val alcohol: Int? = null,        // drinks
    val skippedMeal: Boolean? = null,
    val water: Int? = null,          // glasses
    /** Only asked when an earlier attack has no end: is today's headache still that one? */
    val sameAttack: Boolean? = null,
    /** Undone or removed: the day counts as not logged again. */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
)

/** The night that ENDED on `day`. Times are minutes after midnight. */
@Entity(tableName = "sleep")
data class Sleep(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    val enteredAt: Long,
    val zone: String,
    val bed: Int,
    val wake: Int,
    val awakenings: Int,
) {
    val hours: Double get() = Math.floorMod(wake - bed, 24 * 60) / 60.0
}

/** kind of attack record */
object Kind {
    const val HEADACHE = "headache"
    /** Medicine taken on warning signs only, and no headache followed (so far). */
    const val EARLY = "treated_before_pain"
}

/** One attack. All versions of the same attack share a `uid`. */
@Entity(tableName = "attacks")
data class Attack(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val enteredAt: Long,
    val zone: String,
    val kind: String,
    val startAt: Long,
    val endAt: Long? = null,
    val severity: Int? = null,       // 1-10
    val aura: Boolean? = null,
    val medicine: Boolean = false,
    val medicineName: String = "",
    val painStarted: Boolean? = null, // "Had the pain started when you took it?"
    val helped: String? = null,       // yes / partly / no
    val deleted: Boolean = false,
    /** false = "Not sure of the time". Then only the day of startAt is real; its clock time is just 4 am. */
    @ColumnInfo(defaultValue = "1") val startKnown: Boolean = true,
)

/** First day of a period. Tapping it off adds a row with deleted = true. */
@Entity(tableName = "periods")
data class Period(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    val enteredAt: Long,
    val zone: String,
    val deleted: Boolean = false,
)

/** The 9 warning signs. The key goes into the export; the text goes on screen. */
val SYMPTOMS = listOf(
    "yawning" to "Yawning",
    "fatigue" to "Tiredness",
    "neck" to "Stiff neck",
    "light_sound" to "Light or sound bothers me",
    "concentration" to "Hard to concentrate",
    "cravings" to "Food cravings",
    "thirst" to "Thirst",
    "mood" to "Mood change",
    "urination" to "Frequent urination",
)
