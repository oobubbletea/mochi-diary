package com.localdiary.android.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// Transient commit receipts. No journal text, names, media or chat contents,
// and never part of an exported backup.
@Entity(tableName = "draft_handoffs")
data class DraftHandoff(
    @PrimaryKey val draftKey: String,
    val operation: String,
    val bodyVersion: String?,
    val chatVersion: String?,
    val chatTarget: String?
)

@Dao
interface DraftHandoffDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun record(receipt: DraftHandoff)

    @Query("SELECT * FROM draft_handoffs")
    suspend fun pending(): List<DraftHandoff>

    @Query("DELETE FROM draft_handoffs WHERE draftKey = :key AND operation = :operation")
    suspend fun acknowledge(key: String, operation: String)
}

val migrateDraftHandoffs = object : Migration(31, 32) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS draft_handoffs (
            draftKey TEXT NOT NULL PRIMARY KEY, operation TEXT NOT NULL,
            bodyVersion TEXT, chatVersion TEXT, chatTarget TEXT)""")
    }
}
