package com.soorajux.migrainelog.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** The only ways to touch the saved data. There is deliberately no "update". */
@Dao
abstract class LogDao {
    @Insert abstract suspend fun add(x: CheckIn)
    @Insert abstract suspend fun add(x: Sleep)
    @Insert abstract suspend fun add(x: Attack)
    @Insert abstract suspend fun add(x: Period)

    // A Flow is a live list: the screen redraws by itself whenever a row is added.
    @Query("SELECT * FROM checkins ORDER BY enteredAt, id") abstract fun checkIns(): Flow<List<CheckIn>>
    @Query("SELECT * FROM sleep ORDER BY enteredAt, id") abstract fun sleep(): Flow<List<Sleep>>
    @Query("SELECT * FROM attacks ORDER BY enteredAt, id") abstract fun attacks(): Flow<List<Attack>>
    @Query("SELECT * FROM periods ORDER BY enteredAt, id") abstract fun periods(): Flow<List<Period>>

    @Query("SELECT COUNT(*) FROM checkins WHERE day = :day") abstract suspend fun countCheckIns(day: String): Int

    @Query("DELETE FROM checkins") abstract suspend fun clearCheckIns()
    @Query("DELETE FROM sleep") abstract suspend fun clearSleep()
    @Query("DELETE FROM attacks") abstract suspend fun clearAttacks()
    @Query("DELETE FROM periods") abstract suspend fun clearPeriods()

    @Transaction
    open suspend fun deleteEverything() {
        clearCheckIns(); clearSleep(); clearAttacks(); clearPeriods()
    }
}

@Database(entities = [CheckIn::class, Sleep::class, Attack::class, Period::class], version = 1)
abstract class LogDatabase : RoomDatabase() {
    abstract fun dao(): LogDao

    companion object {
        @Volatile private var saved: LogDatabase? = null

        fun get(context: Context): LogDatabase = saved ?: synchronized(this) {
            saved ?: Room.databaseBuilder(context.applicationContext, LogDatabase::class.java, "log.db")
                .build().also { saved = it }
        }
    }
}
