package com.nagabhushansn95.financetracker.data.prices

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

/**
 * One price history: a fund's NAVs ("AMFI:<scheme code>") or a stock's closing prices ("YAHOO:<ticker>"). The key
 * is the source's own, never an instrument id, so a history is always the exact scheme or listing it names and
 * still fits after the main database is restored.
 */
@Entity(tableName = "series")
data class PriceSeries(
    @PrimaryKey @ColumnInfo(name = "series_key") val key: String,
    /** Epoch day the whole series was last fetched; a split dated after it means the past has been rewritten. */
    @ColumnInfo(name = "full_fetch_day") val fullFetchDay: Long,
    /** Changes with every write to the series, so a reader knows to compute again. */
    val stamp: Long,
    /** Epoch day a stock's other listings were last looked at for a longer history than this one. */
    @ColumnInfo(name = "probed_day") val probedDay: Long = fullFetchDay,
    /** Why the series holds nothing (the source has none, or disagrees with AMFI); shown in place of the scores. */
    val problem: String? = null,
)

@Entity(tableName = "points", primaryKeys = ["series_key", "day"])
data class StoredPoint(
    @ColumnInfo(name = "series_key") val key: String,
    /** Epoch day of the observation. */
    val day: Long,
    val price: Double,
)

@Dao
abstract class PriceHistoryDao {
    @Query("SELECT * FROM series")
    abstract fun observeSeries(): Flow<List<PriceSeries>>

    @Query("SELECT * FROM series")
    abstract suspend fun allSeries(): List<PriceSeries>

    @Query("SELECT * FROM series WHERE series_key = :key")
    abstract suspend fun series(key: String): PriceSeries?

    @Query("SELECT * FROM points WHERE series_key = :key ORDER BY day")
    abstract suspend fun points(key: String): List<StoredPoint>

    @Query("SELECT MAX(day) FROM points WHERE series_key = :key")
    abstract suspend fun lastDay(key: String): Long?

    @Query("SELECT COUNT(*) FROM points WHERE series_key = :key")
    abstract suspend fun count(key: String): Int

    @Upsert
    abstract suspend fun upsertSeries(series: PriceSeries)

    @Upsert
    abstract suspend fun upsertPoints(points: List<StoredPoint>)

    @Query("DELETE FROM points WHERE series_key = :key")
    abstract suspend fun deletePoints(key: String)

    @Query("DELETE FROM series WHERE series_key = :key")
    abstract suspend fun deleteSeries(key: String)

    @Query("DELETE FROM points WHERE day < :day")
    abstract suspend fun deletePointsBefore(day: Long)

    /** The whole series anew. */
    @Transaction
    open suspend fun replace(series: PriceSeries, points: List<StoredPoint>) {
        deletePoints(series.key)
        upsertPoints(points)
        upsertSeries(series)
    }

    /** New days added, days already there corrected. */
    @Transaction
    open suspend fun merge(series: PriceSeries, points: List<StoredPoint>) {
        upsertPoints(points)
        upsertSeries(series)
    }

    @Transaction
    open suspend fun drop(key: String) {
        deletePoints(key)
        deleteSeries(key)
    }
}

/**
 * The price histories behind the position scores, in a file of their own ("price_history.db"). It is a cache:
 * everything in it can be fetched again, so it is no part of the backup or of a restore, the main schema knows
 * nothing of it, and a version change simply empties it.
 */
@Database(entities = [PriceSeries::class, StoredPoint::class], version = 2, exportSchema = false)
abstract class PriceHistoryDatabase : RoomDatabase() {
    abstract fun dao(): PriceHistoryDao

    companion object {
        const val DATABASE_NAME = "price_history.db"

        @Volatile
        private var instance: PriceHistoryDatabase? = null

        fun getInstance(context: Context): PriceHistoryDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PriceHistoryDatabase::class.java,
                    DATABASE_NAME
                ).configure().build().also { instance = it }
            }

        /** For tests. */
        fun inMemory(context: Context): PriceHistoryDatabase =
            Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                PriceHistoryDatabase::class.java
            )
                .configure().build()

        private fun RoomDatabase.Builder<PriceHistoryDatabase>.configure() =
            setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO)
                .fallbackToDestructiveMigration(dropAllTables = true)
    }
}
