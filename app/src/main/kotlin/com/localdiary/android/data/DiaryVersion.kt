package com.localdiary.android.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName="diary_history",primaryKeys=["parent","savedAt"],
    foreignKeys=[ForeignKey(entity=DiaryEntry::class,parentColumns=["id"],childColumns=["parent"],onDelete=ForeignKey.CASCADE)])
data class DiaryVersion(val parent:String,val savedAt:Long,val content:String,val photos:List<String>)

@Dao
interface VersionDao {
    @Query("SELECT * FROM diary_history WHERE parent=:id ORDER BY savedAt DESC")
    suspend fun list(id:String):List<DiaryVersion>

    @Query("SELECT * FROM diary_history WHERE parent=:id ORDER BY savedAt DESC")
    fun watch(id:String):Flow<List<DiaryVersion>>

    @Query("SELECT * FROM diary_history WHERE parent IN (SELECT id FROM diary_entries WHERE deletedAt IS NULL) ORDER BY parent,savedAt DESC")
    suspend fun snapshot():List<DiaryVersion>

    @Query("SELECT parent,MAX(savedAt) AS latest FROM diary_history WHERE parent IN (SELECT id FROM diary_entries WHERE deletedAt IS NULL) GROUP BY parent")
    fun stamps():Flow<List<HistoryStamp>>

    @Query("SELECT * FROM diary_history WHERE parent IN (SELECT id FROM diary_entries WHERE deletedAt<=:cutoff)")
    suspend fun expiring(cutoff:Long):List<DiaryVersion>

    @Insert suspend fun add(item:DiaryVersion)
    @Delete suspend fun remove(items:List<DiaryVersion>)
}
data class HistoryStamp(val parent:String,val latest:Long)
