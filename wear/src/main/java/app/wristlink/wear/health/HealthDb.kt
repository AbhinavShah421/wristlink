package app.wristlink.wear.health

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import app.wristlink.wear.companion.HealthRecord
import kotlin.random.Random

/** A reading to store; the id is assigned by the database. */
data class NewSample(val type: Int, val startEpochSeconds: Long, val durationSeconds: Int, val value: Float)

/**
 * Health readings waiting to be copied to Apple Health. Rows are deleted once the iPhone
 * confirms they are saved, and readings older than [RETENTION_DAYS] are dropped.
 */
class HealthDb(context: Context) : SQLiteOpenHelper(context, "health.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE samples (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                type INTEGER NOT NULL,
                start_s INTEGER NOT NULL,
                duration_s INTEGER NOT NULL,
                value REAL NOT NULL)""",
        )
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value INTEGER NOT NULL)")
        db.insert("meta", null, ContentValues().apply {
            put("key", KEY_EPOCH)
            put("value", Random.nextLong(1, 0xFFFFFFFFL))
        })
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Random per-install number; with the row id it makes each reading globally unique. */
    val epoch: Long by lazy {
        readableDatabase.rawQuery("SELECT value FROM meta WHERE key = ?", arrayOf(KEY_EPOCH)).use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        }
    }

    @Synchronized
    fun insert(samples: List<NewSample>) {
        writableDatabase.transaction {
            samples.forEach { s ->
                insert("samples", null, ContentValues().apply {
                    put("type", s.type)
                    put("start_s", s.startEpochSeconds)
                    put("duration_s", s.durationSeconds)
                    put("value", s.value)
                })
            }
        }
    }

    @Synchronized
    fun after(afterId: Long, limit: Int): List<HealthRecord> =
        readableDatabase.rawQuery(
            "SELECT id, type, start_s, duration_s, value FROM samples WHERE id > ? ORDER BY id LIMIT ?",
            arrayOf(afterId.toString(), limit.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(HealthRecord(c.getLong(0), c.getInt(1), c.getLong(2), c.getInt(3), c.getFloat(4)))
                }
            }
        }

    /** Highest id ever assigned (ids are never reused, even after deletes). */
    @Synchronized
    fun maxId(): Long =
        readableDatabase.rawQuery("SELECT seq FROM sqlite_sequence WHERE name = 'samples'", null).use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        }

    @Synchronized
    fun deleteUpTo(id: Long) {
        writableDatabase.delete("samples", "id <= ?", arrayOf(id.toString()))
    }

    @Synchronized
    fun pruneOld(nowEpochSeconds: Long) {
        val cutoff = nowEpochSeconds - RETENTION_DAYS * 24 * 3600
        writableDatabase.delete("samples", "start_s < ?", arrayOf(cutoff.toString()))
    }

    @Synchronized
    fun pendingCount(): Long =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM samples", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    private companion object {
        const val KEY_EPOCH = "epoch"
        const val RETENTION_DAYS = 14L
    }
}
