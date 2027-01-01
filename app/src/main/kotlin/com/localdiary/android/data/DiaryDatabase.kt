package com.localdiary.android.data

import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray

@Entity(tableName = "diary_entries", indices = [Index(value = ["epochDay", "createdAt"])])
data class DiaryEntry(
    @PrimaryKey val id: String,
    val epochDay: Long,
    val createdAt: Long,
    val title: String,
    val markdown: String,
    @ColumnInfo(defaultValue = "'[]'") val photoOffsets: List<Int> = emptyList(),
    @ColumnInfo(defaultValue = "NULL") val placeGroup: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeName: String? = null,
    @ColumnInfo(defaultValue = "'[]'") val photos: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "'[]'") val moods: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "NULL") val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "'[]'") val comments: List<RecordComment> = emptyList(),
    @ColumnInfo(defaultValue = "NULL") val weather: String? = null,
    @ColumnInfo(defaultValue = "''") val lettering:String = "",
)

enum class FoodKind { Meal, Drink }

enum class DrinkTemperature(val label: String) {
    Hot("热"), RoomTemp("常温"), NoIce("去冰"), LessIce("少冰"), RegularIce("正常冰");

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value }
    }
}

enum class DrinkSugar(val label:String) {
    None("无糖"), One("一分糖"), Three("三分糖"), Half("五分糖"), Seven("七分糖"), Full("全糖");
    companion object { fun parse(name:String?)=entries.firstOrNull { it.name==name } }
}

data class FoodDetails(
    val foodKind: FoodKind? = null,
    @ColumnInfo(defaultValue = "''") val shopName: String = "",
    @ColumnInfo(defaultValue = "''") val drinkName: String = "",
    @ColumnInfo(defaultValue = "''") val nextOrder: String = "",
    @ColumnInfo(defaultValue = "NULL") val drinkCategory: String? = null,
    @ColumnInfo(defaultValue = "NULL") val drinkTemperature: DrinkTemperature? = null,
    @ColumnInfo(defaultValue = "NULL") val drinkSugar: DrinkSugar? = null,
)

@Entity(tableName = "thoughts", indices = [Index(value = ["createdAt"])])
data class Thought(
    @PrimaryKey val id: String,
    val createdAt: Long,
    val zoneId: String,
    val text: String,
    @ColumnInfo(defaultValue = "0") val isFood: Boolean = false,
    @Embedded val foodDetails: FoodDetails = FoodDetails(),
    @ColumnInfo(defaultValue = "NULL") val placeGroup: String? = null,
    val mood: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeName: String? = null,
    @ColumnInfo(defaultValue = "'[]'") val photos: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "NULL") val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "'[]'") val comments: List<RecordComment> = emptyList(),
    @ColumnInfo(defaultValue = "''") val dialogue: String = "",
)

// Projection for local photo picking. Keep text, conversations and comments out of this query.
data class AlbumSource(val sourceKey:String,val epochDay:Long?,val createdAt:Long,val zoneId:String?,
    val placeGroup:String?,val latitude:Double?,val longitude:Double?,val photos:List<String>)

// A destination recheck only needs attachment locations. Loading every long
// entry, message, health note and past version again can exhaust the heap.
data class BackupSource(val section:String, val id:String, val day:Long?, val stamp:Long,
    val zone:String?, val files:List<String>, val owners:List<String>)

@Dao
interface DiaryDao {
    @Query("""
        SELECT 'diary' AS section, id, epochDay AS day, createdAt AS stamp, NULL AS zone,
            photos AS files, '[]' AS owners
        FROM diary_entries WHERE deletedAt IS NULL AND photos <> '[]'
        UNION ALL
        SELECT 'history', h.parent, d.epochDay, h.savedAt, NULL, h.photos, '[]'
        FROM diary_history h INNER JOIN diary_entries d ON d.id = h.parent
        WHERE d.deletedAt IS NULL AND h.photos <> '[]'
        UNION ALL
        SELECT CASE WHEN isFood THEN 'food' ELSE 'thought' END, id, NULL, createdAt, zoneId, photos, '[]'
        FROM thoughts WHERE deletedAt IS NULL AND photos <> '[]'
        UNION ALL
        SELECT 'visit', id, day, 0, NULL, reports, '[]' FROM visits WHERE reports <> '[]'
        UNION ALL
        SELECT 'item/' || kind, id, epochDay, createdAt, NULL, photos,
            CASE WHEN kind = 'postcard' THEN recordKeys ELSE '[]' END
        FROM keepsakes WHERE photos <> '[]'
    """)
    suspend fun backupSources():List<BackupSource>

    @Query("SELECT EXISTS(SELECT 1 FROM diary_entries WHERE epochDay >= :start AND epochDay < :end)")
    suspend fun hasWrittenYear(start:Long,end:Long):Boolean

    @Query("""
        SELECT 'diary/' || id FROM diary_entries WHERE deletedAt IS NULL AND instr(photos,:quoted)>0
        UNION ALL
        SELECT (CASE WHEN isFood THEN 'food/' ELSE 'thought/' END) || id
        FROM thoughts WHERE deletedAt IS NULL AND instr(photos,:quoted)>0
        LIMIT 2
    """)
    suspend fun photoOwners(quoted:String):List<String>

    @Query("""
        SELECT 'Diary/' || id AS sourceKey, epochDay, createdAt, NULL AS zoneId, placeGroup, latitude, longitude, photos
        FROM diary_entries WHERE deletedAt IS NULL AND (photos != '[]' OR placeGroup IS NOT NULL)
        UNION ALL
        SELECT (CASE WHEN isFood THEN 'Food/' ELSE 'Thought/' END) || id, NULL, createdAt, zoneId,
            placeGroup, latitude, longitude, photos
        FROM thoughts WHERE deletedAt IS NULL AND (photos != '[]' OR placeGroup IS NOT NULL)
    """)
    suspend fun albumSources():List<AlbumSource>

    @Query("SELECT * FROM diary_entries WHERE deletedAt IS NULL ORDER BY epochDay, createdAt, id")
    suspend fun snapshot(): List<DiaryEntry>

    @Query("SELECT * FROM diary_entries WHERE deletedAt IS NULL AND epochDay >= :start AND epochDay < :end ORDER BY epochDay, createdAt, id")
    suspend fun betweenDays(start: Long, end: Long): List<DiaryEntry>

    @Query("SELECT * FROM diary_entries WHERE deletedAt IS NULL ORDER BY epochDay DESC, createdAt DESC, id DESC")
    fun observeAll(): Flow<List<DiaryEntry>>

    @Query("SELECT id FROM diary_entries WHERE deletedAt IS NULL ORDER BY id")
    fun activeIds(): Flow<List<String>>

    @Query("SELECT * FROM diary_entries WHERE id = :id")
    suspend fun find(id: String): DiaryEntry?

    @Query("SELECT * FROM diary_entries WHERE id = :id AND deletedAt IS NULL")
    fun watchActive(id:String): Flow<DiaryEntry?>

    @Query("UPDATE diary_entries SET placeGroup=:groupId WHERE id=:id")
    suspend fun group(id: String, groupId: String?)

    @Upsert
    suspend fun save(entry: DiaryEntry)

    @Query("DELETE FROM diary_entries WHERE id = :id")
    suspend fun delete(id: String)
}

internal suspend fun DiaryDao.inYear(year: Int): List<DiaryEntry> {
    val first = java.time.LocalDate.of(year, 1, 1)
    return betweenDays(first.toEpochDay(), first.plusYears(1).toEpochDay())
}

@Dao
interface ThoughtDao {
    @Query("SELECT * FROM thoughts WHERE deletedAt IS NULL ORDER BY createdAt, id")
    suspend fun snapshot(): List<Thought>

    @Query("SELECT * FROM thoughts WHERE deletedAt IS NULL AND createdAt >= :start AND createdAt < :end ORDER BY createdAt, id")
    suspend fun betweenInstants(start: Long, end: Long): List<Thought>

    @Query("SELECT * FROM thoughts WHERE isFood = :food AND deletedAt IS NULL ORDER BY createdAt DESC, id DESC")
    fun observeAll(food: Boolean = false): Flow<List<Thought>>

    @Query("SELECT * FROM thoughts WHERE id = :id")
    suspend fun find(id: String): Thought?

    @Query("""UPDATE thoughts SET placeName=:name WHERE id=:id AND deletedAt IS NULL AND latitude=:lat AND longitude=:lon
        AND placeName IS :previousName""")
    suspend fun refineName(id: String, lat: Double, lon: Double, previousName: String?, name: String): Int

    @Query("UPDATE thoughts SET placeGroup=:groupId WHERE id=:id")
    suspend fun group(id: String, groupId: String?)

    @Upsert
    suspend fun save(thought: Thought)

    @Query("DELETE FROM thoughts WHERE id = :id")
    suspend fun delete(id: String)
}

data class RecordComment(val id: String, val timestamp: String, val text: String) {
    fun time(): java.time.ZonedDateTime = java.time.ZonedDateTime.parse(timestamp)
}

class PhotoReferences {
    @TypeConverter fun encodeComments(value: List<RecordComment>): String = JSONArray().apply {
        value.forEach { put(JSONArray().put(it.id).put(it.timestamp).put(it.text)) }
    }.toString()
    @TypeConverter fun decodeComments(value: String): List<RecordComment> = JSONArray(value).let { rows ->
        List(rows.length()) { i -> rows.getJSONArray(i).let {
            RecordComment(it.getString(0),it.getString(1),it.getString(2)).also { comment ->
                require(comment.id.isNotBlank() && comment.text.isNotBlank())
                comment.time()
            }
        } }.also { require(it.distinctBy(RecordComment::id).size == it.size) }
    }

    @TypeConverter fun encodeVisitDays(value:List<VisitDay>)=value.dailyJson().toString()
    @TypeConverter fun decodeVisitDays(value:String)=JSONArray(value).visitDays()

    @TypeConverter fun encodeOffsets(value: List<Int>): String = JSONArray(value).toString()
    @TypeConverter fun decodeOffsets(value: String): List<Int> = JSONArray(value).let { a -> List(a.length()) { a.getInt(it) } }

    @TypeConverter
    fun encode(references: List<String>): String = JSONArray(references).toString()

    @TypeConverter
    fun decode(value: String): List<String> {
        val array = JSONArray(value)
        return List(array.length()) { array.getString(it) }
    }
}

val migratePlaceGroups = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN placeGroup TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN placeGroup TEXT DEFAULT NULL")
    }
}

val migratePhotoOffsets = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN photoOffsets TEXT NOT NULL DEFAULT '[]'")
    }
}

val migrateDiaryTitles = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val ids = db.query("SELECT id FROM diary_entries WHERE title <> ''").use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }
        val codec = PhotoReferences()
        for (id in ids) {
            val content = db.query("SELECT title, markdown, photoOffsets FROM diary_entries WHERE id = ?", arrayOf(id)).use {
                check(it.moveToFirst())
                mergeDiaryTitle(it.getString(0), it.getString(1), codec.decodeOffsets(it.getString(2)))
            }
            db.execSQL("UPDATE diary_entries SET title = '', markdown = ?, photoOffsets = ? WHERE id = ?",
                arrayOf(content.body, codec.encodeOffsets(content.offsets), id))
        }
    }
}

val migrateRecentlyDeleted = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN deletedAt INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN deletedAt INTEGER DEFAULT NULL")
    }
}

val migrateDrinkCategory = object : Migration(18,19) {
    override fun migrate(db:SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN drinkCategory TEXT DEFAULT NULL")
    }
}

val migrateDrinkTemperature = object : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN drinkTemperature TEXT DEFAULT NULL")
    }
}

val migrateJournalExtras = object : Migration(21,22) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN drinkSugar TEXT DEFAULT NULL")
        db.execSQL("""CREATE TABLE diary_history (parent TEXT NOT NULL, savedAt INTEGER NOT NULL,
            content TEXT NOT NULL, photos TEXT NOT NULL, PRIMARY KEY(parent,savedAt),
            FOREIGN KEY(parent) REFERENCES diary_entries(id) ON DELETE CASCADE)""")
    }
}

val migrateDiaryWeather = object : Migration(24, 25) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN weather TEXT DEFAULT NULL")
    }
}

val migrateLettering = object : Migration(28,29) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN lettering TEXT NOT NULL DEFAULT ''")
    }
}

val migrateThoughtChats = object : Migration(35,36) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN dialogue TEXT NOT NULL DEFAULT ''")
    }
}

@Database(entities = [DiaryVersion::class, DiaryEntry::class, Thought::class, Person::class, Visit::class, AnnualDate::class, Keepsake::class, RemovedItem::class, DraftHandoff::class], version = 36)
@TypeConverters(PhotoReferences::class)
abstract class DiaryDatabase : RoomDatabase() {
    abstract fun keepsakes(): KeepsakeDao
    abstract fun personal(): PersonalDao
    abstract fun versions(): VersionDao
    abstract fun diaries(): DiaryDao
    abstract fun trash(): TrashDao
    abstract fun handoffs(): DraftHandoffDao
    abstract fun thoughts(): ThoughtDao
}

val migrateRecordComments = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN comments TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN comments TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN nextOrder TEXT NOT NULL DEFAULT ''")
    }
}

val migrateThoughtMood = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN mood TEXT")
    }
}

val migrateDrinkDetails = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN foodKind TEXT")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN shopName TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN drinkName TEXT NOT NULL DEFAULT ''")
    }
}

val migrateFoodAlbum = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN isFood INTEGER NOT NULL DEFAULT 0")
    }
}

val migrateDiaryMoods = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN moods TEXT NOT NULL DEFAULT '[]'")
    }
}

val migrateThoughtLocations = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE thoughts ADD COLUMN latitude REAL")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN longitude REAL")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN placeName TEXT")
    }
}

val migrateDiaryLocations = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN latitude REAL")
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN longitude REAL")
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN placeName TEXT")
    }
}

val migrateDiaryPhotos = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE diary_entries ADD COLUMN photos TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE thoughts ADD COLUMN photos TEXT NOT NULL DEFAULT '[]'")
    }
}
