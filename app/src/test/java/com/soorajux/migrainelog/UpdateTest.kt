package com.soorajux.migrainelog

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.soorajux.migrainelog.data.LogDatabase
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Installing a new version over an old one must keep every entry. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class UpdateTest {
    @Test fun entriesFromVersion1Survive() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath("old.db").also { it.parentFile!!.mkdirs() }
        val plan = JSONObject(File("schemas/com.soorajux.migrainelog.data.LogDatabase/1.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->        // a phone with the first version
            val tables = plan.getJSONArray("entities")
            for (i in 0 until tables.length()) tables.getJSONObject(i).let {
                old.execSQL(it.getString("createSql").replace("\${TABLE_NAME}", it.getString("tableName"))) }
            val setup = plan.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO checkins (day, enteredAt, zone, quick, headache, stress) VALUES ('2026-12-24', 5, 'Asia/Kolkata', 0, 1, 6)")
            old.execSQL("INSERT INTO attacks (uid, enteredAt, zone, kind, startAt, severity, medicine, medicineName, deleted) " +
                "VALUES ('a', 5, 'Asia/Kolkata', 'headache', 4, 7, 1, 'X', 0)")
            old.version = 1
        }
        val db = Room.databaseBuilder(context, LogDatabase::class.java, "old.db").allowMainThreadQueries().build()
        runBlocking {
            val c = db.dao().checkIns().first().single(); val a = db.dao().attacks().first().single()
            assertEquals(6, c.stress); assertTrue(c.headache); assertFalse(c.deleted); assertNull(c.sameAttack)
            assertEquals(7, a.severity); assertEquals("X", a.medicineName); assertTrue(a.startKnown)
        }
        db.close()
    }
}
