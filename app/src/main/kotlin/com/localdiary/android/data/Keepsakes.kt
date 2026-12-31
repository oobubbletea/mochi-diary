package com.localdiary.android.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "keepsakes")
data class Keepsake(
    @PrimaryKey val id: String,
    val kind: String,
    val title: String,
    val note: String = "",
    val recordKeys: List<String> = emptyList(),
    val photos: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val epochDay: Long? = null,
    // Non-owning photo bookmark. Only photos contains files owned by this row.
    val sourcePhotoKey: String? = null,
    val topicIcon: String? = null,
)

val migrateTopicIcon = object : Migration(26, 27) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE keepsakes ADD COLUMN topicIcon TEXT")
    }
}

val migratePhotoBookmarks = object : Migration(23, 24) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE keepsakes ADD COLUMN sourcePhotoKey TEXT")
    }
}

@Dao
interface KeepsakeDao {
    @Query("""
        SELECT 'diary/' || id FROM diary_entries WHERE deletedAt IS NULL AND id IN (:ids)
        UNION ALL
        SELECT (CASE WHEN isFood THEN 'food/' ELSE 'thought/' END) || id
        FROM thoughts WHERE deletedAt IS NULL AND id IN (:ids)
    """)
    suspend fun activeSources(ids: List<String>): List<String>

    @Query("SELECT * FROM keepsakes WHERE kind='letter' AND epochDay=:day")
    suspend fun lettersOn(day:Long):List<Keepsake>
    @Query("SELECT * FROM keepsakes WHERE kind='postcard' AND sourcePhotoKey=:fingerprint ORDER BY createdAt DESC")
    suspend fun postcards(fingerprint:String):List<Keepsake>
    @Query("SELECT * FROM keepsakes WHERE kind='postcard' ORDER BY createdAt DESC")
    fun postcardNotes():Flow<List<Keepsake>>

    @Query("DELETE FROM keepsakes WHERE kind='postcard' AND photos='[]' AND recordKeys IN (:encodedOwners)")
    suspend fun purgePostcards(encodedOwners: Array<String>)

    @Query("SELECT * FROM keepsakes ORDER BY createdAt DESC, id") fun observe(): Flow<List<Keepsake>>
    @Query("SELECT * FROM keepsakes ORDER BY createdAt DESC, id") suspend fun snapshot(): List<Keepsake>
    @Query("SELECT * FROM keepsakes WHERE kind='cover' AND epochDay >= :start AND epochDay < :end ORDER BY createdAt DESC, id")
    suspend fun coversBetween(start: Long, end: Long): List<Keepsake>
    @Query("SELECT * FROM keepsakes WHERE id=:id") suspend fun find(id: String): Keepsake?
    @Query("SELECT * FROM keepsakes WHERE kind='favorite' AND sourcePhotoKey=:key")
    suspend fun bookmarksFor(key: String): List<Keepsake>
    @Query("SELECT * FROM keepsakes WHERE kind='favorite' AND title='对话'")
    suspend fun chatBookmarks():List<Keepsake>
    @Upsert suspend fun save(row: Keepsake)
    @Query("DELETE FROM keepsakes WHERE id=:id") suspend fun delete(id: String)
}

val migrateKeepsakes = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS keepsakes (id TEXT NOT NULL PRIMARY KEY,
            kind TEXT NOT NULL, title TEXT NOT NULL, note TEXT NOT NULL, recordKeys TEXT NOT NULL,
            photos TEXT NOT NULL, createdAt INTEGER NOT NULL, completedAt INTEGER, epochDay INTEGER)""")
    }
}
