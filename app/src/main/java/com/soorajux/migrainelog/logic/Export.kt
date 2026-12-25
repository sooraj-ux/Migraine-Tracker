package com.soorajux.migrainelog.logic

import com.soorajux.migrainelog.data.Attack
import com.soorajux.migrainelog.data.CheckIn
import com.soorajux.migrainelog.data.Period
import com.soorajux.migrainelog.data.Sleep
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/*
 * The export: one zip with four CSV files. EVERY version of every entry is included,
 * with the time it was entered. An empty cell means "not answered".
 * The Python reader is simulation/migsim/app_data.py; change both together.
 */

private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")
private fun time(t: Long?, zone: String) = t?.let { ISO.format(Instant.ofEpochMilli(it).atZone(ZoneId.of(zone))) }
private fun clock(minutes: Int) = "%02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)

private fun cell(x: Any?): String {
    val s = when (x) { null -> ""; true -> "1"; false -> "0"; else -> x.toString() }
    return if (s.any { it in ",\"\n\r" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}

private fun csv(header: String, rows: List<List<Any?>>) =
    (listOf(header) + rows.map { r -> r.joinToString(",") { cell(it) } }).joinToString("\n", postfix = "\n")

fun checkInsCsv(x: List<CheckIn>) = csv(
    "day,entered_at,quick,headache,stress,mood,symptoms,caffeine,alcohol,skipped_meal,water,same_attack,deleted",
    x.map {
        listOf(it.day, time(it.enteredAt, it.zone), it.quick, it.headache, it.stress, it.mood,
            it.symptoms?.ifEmpty { "none" }, it.caffeine, it.alcohol, it.skippedMeal, it.water, it.sameAttack, it.deleted)
    },
)

fun sleepCsv(x: List<Sleep>) = csv(
    "day,entered_at,bed,wake,awakenings",
    x.map { listOf(it.day, time(it.enteredAt, it.zone), clock(it.bed), clock(it.wake), it.awakenings) },
)

fun attacksCsv(x: List<Attack>) = csv(
    "attack,entered_at,kind,start,end,severity,aura,medicine,medicine_name,pain_started,helped,deleted,start_known",
    x.map {
        listOf(it.uid, time(it.enteredAt, it.zone), it.kind, time(it.startAt, it.zone), time(it.endAt, it.zone),
            it.severity, it.aura, it.medicine, it.medicineName, it.painStarted, it.helped, it.deleted, it.startKnown)
    },
)

fun periodsCsv(x: List<Period>) = csv(
    "day,entered_at,deleted", x.map { listOf(it.day, time(it.enteredAt, it.zone), it.deleted) },
)

fun writeZip(out: OutputStream, c: List<CheckIn>, s: List<Sleep>, a: List<Attack>, p: List<Period>) {
    ZipOutputStream(out).use { zip ->
        for ((name, text) in listOf("checkins.csv" to checkInsCsv(c), "sleep.csv" to sleepCsv(s),
            "attacks.csv" to attacksCsv(a), "periods.csv" to periodsCsv(p))) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(text.toByteArray())
            zip.closeEntry()
        }
    }
}
