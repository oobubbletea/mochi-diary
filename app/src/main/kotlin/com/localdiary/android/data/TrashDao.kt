package com.localdiary.android.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.withTransaction
import com.localdiary.android.releasePast
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

@androidx.room.Entity(tableName="removed_items")
data class RemovedItem(@androidx.room.PrimaryKey val id:String,val kind:String,val preview:String,
    val photos:List<String>,val deletedAt:Long,val payload:String)

val migrateRemovedItems=object:androidx.room.migration.Migration(19,20){
    override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase){
        db.execSQL("CREATE TABLE IF NOT EXISTS removed_items (id TEXT NOT NULL PRIMARY KEY,kind TEXT NOT NULL,preview TEXT NOT NULL,photos TEXT NOT NULL,deletedAt INTEGER NOT NULL,payload TEXT NOT NULL)")
    }
}

internal const val retentionMillis = 30L * 24 * 60 * 60 * 1000

data class DeletedRecord(val id: String, val kind: String, val preview: String, val photos: List<String>, val deletedAt: Long,
    val epochDay: Long? = null, val createdAt: Long? = null, val zoneId: String? = null)

private const val deletedRows = """
    SELECT id, '日记' AS kind, markdown AS preview, photos, deletedAt,
        epochDay, NULL AS createdAt, NULL AS zoneId FROM diary_entries WHERE deletedAt IS NOT NULL
    UNION ALL
    SELECT id, CASE WHEN isFood THEN '吃喝' ELSE '碎碎念' END AS kind,
    trim(shopName || ' ' || drinkName || ' ' || text) AS preview,
    photos, deletedAt, NULL, createdAt, zoneId FROM thoughts WHERE deletedAt IS NOT NULL
    UNION ALL SELECT id,kind,preview,photos,deletedAt,NULL,NULL,NULL FROM removed_items
"""

@Dao
interface TrashDao {
    @androidx.room.Insert suspend fun keep(row:RemovedItem)
    @Query("SELECT * FROM removed_items WHERE id=:id") suspend fun item(id:String):RemovedItem?
    @Query("DELETE FROM removed_items WHERE id=:id") suspend fun release(id:String)
    @Query("DELETE FROM removed_items WHERE deletedAt<=:cutoff") suspend fun purgeItems(cutoff:Long)

    // The lifetime observer only needs one timestamp, even for long diaries with many attachments.
    @Query("""SELECT MIN(stamp) FROM (
        SELECT MIN(deletedAt) AS stamp FROM diary_entries
        UNION ALL SELECT MIN(deletedAt) FROM thoughts
        UNION ALL SELECT MIN(deletedAt) FROM removed_items
    )""")
    fun oldestDeletion(): Flow<Long?>

    @Query("""SELECT CASE WHEN :diary THEN (SELECT deletedAt FROM diary_entries WHERE id = :id)
        ELSE (SELECT deletedAt FROM thoughts WHERE id = :id) END""")
    fun deletionStamp(id: String, diary: Boolean): Flow<Long?>

    @Query(deletedRows + " ORDER BY deletedAt DESC, id")
    fun observe(): Flow<List<DeletedRecord>>

    @Query("SELECT * FROM (" + deletedRows + ") WHERE deletedAt <= :cutoff")
    suspend fun expired(cutoff: Long): List<DeletedRecord>

    @Query("UPDATE diary_entries SET deletedAt=:now WHERE id=:id AND deletedAt IS NULL")
    suspend fun trashDiary(id: String, now: Long): Int

    @Query("UPDATE thoughts SET deletedAt=:now WHERE id=:id AND deletedAt IS NULL")
    suspend fun trashThought(id: String, now: Long): Int

    @Query("UPDATE diary_entries SET deletedAt=NULL WHERE id=:id AND deletedAt=:stamp AND deletedAt > :cutoff")
    suspend fun restoreDiary(id: String, stamp: Long, cutoff: Long): Int

    @Query("UPDATE thoughts SET deletedAt=NULL WHERE id=:id AND deletedAt=:stamp AND deletedAt > :cutoff")
    suspend fun restoreThought(id: String, stamp: Long, cutoff: Long): Int

    @Query("DELETE FROM diary_entries WHERE deletedAt <= :cutoff")
    suspend fun purgeDiaries(cutoff: Long)

    @Query("DELETE FROM thoughts WHERE deletedAt <= :cutoff")
    suspend fun purgeThoughts(cutoff: Long)

    @Query("""SELECT EXISTS(SELECT 1 FROM diary_entries WHERE instr(photos,:quotedRef)>0)
        OR EXISTS(SELECT 1 FROM diary_history WHERE instr(photos,:quotedRef)>0)
        OR EXISTS(SELECT 1 FROM thoughts WHERE instr(photos,:quotedRef)>0)
        OR EXISTS(SELECT 1 FROM removed_items WHERE instr(photos,:quotedRef)>0)
        OR EXISTS(SELECT 1 FROM visits WHERE instr(reports,:quotedRef)>0)
        OR EXISTS(SELECT 1 FROM keepsakes WHERE instr(photos,:quotedRef)>0)""")
    suspend fun usesPhoto(quotedRef: String): Boolean
}

internal suspend fun TrashDao.restore(id: String, diary: Boolean, stamp: Long): Boolean {
    val cutoff = System.currentTimeMillis() - retentionMillis
    return (if (diary) restoreDiary(id, stamp, cutoff) else restoreThought(id, stamp, cutoff)) == 1
}

internal suspend fun DiaryDatabase.purgeExpired(photos: LocalPhotos, now: Long = System.currentTimeMillis()) =
    withContext(NonCancellable) {
        // Deletion invalidates the observer that launched this job. Finish both
        // phases, but never remove a file until the DB deletion is durable.
        val retired = withTransaction {
            val dao = trash()
            val cutoff = now - retentionMillis
            val expired = dao.expired(cutoff)
            if (expired.isEmpty()) return@withTransaction emptyList<String>()
            val history = versions().expiring(cutoff).flatMap { it.photos }
            // Match the exact single-owner JSON stored by Room. The same
            // photo, or even the same ID, can also belong to another record.
            val owners = expired.mapNotNull { row ->
                when {
                    row.epochDay != null -> "diary/" + row.id
                    row.createdAt != null -> (if (row.kind == "吃喝") "food/" else "thought/") + row.id
                    else -> null
                }
            }
            val codec = PhotoReferences()
            for (batch in owners.chunked(500)) {
                keepsakes().purgePostcards(Array(batch.size) { codec.encode(listOf(batch[it])) })
            }
            dao.purgeDiaries(cutoff)
            dao.purgeThoughts(cutoff)
            dao.purgeItems(cutoff)
            expired.flatMap { it.photos } + history
        }
        releasePast(photos, retired)
    }

