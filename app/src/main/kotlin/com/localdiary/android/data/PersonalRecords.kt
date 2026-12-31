package com.localdiary.android.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "people")
data class Person(@PrimaryKey val id: String, val name: String, val aliases: List<String> = emptyList(),
    val relationship: String = "", val mentions: List<String> = emptyList(), val meetings: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "'[]'") val excluded: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "''") val avatar: String = "",
    // Month * 100 + day; no birth year required. metDay is a LocalDate epoch day.
    val birthday: Int? = null, val metDay: Long? = null,
    @ColumnInfo(defaultValue = "'[]'") val chatAvatars:List<String> = emptyList())

val migrateChatAvatars = object : Migration(29,30) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE people ADD COLUMN chatAvatars TEXT NOT NULL DEFAULT '[]'")
    }
}

val migratePersonDates = object : Migration(25, 26) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE people ADD COLUMN birthday INTEGER")
        db.execSQL("ALTER TABLE people ADD COLUMN metDay INTEGER")
    }
}

val migratePersonAvatars = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE people ADD COLUMN avatar TEXT NOT NULL DEFAULT ''")
    }
}

data class VisitDay(val day:Long, val symptoms:String, val temperatureTenths:Int?, val care:String) {
    init {
        java.time.LocalDate.ofEpochDay(day)
        require(temperatureTenths==null || temperatureTenths in 100..999)
        require(symptoms.isNotBlank() || temperatureTenths!=null || care.isNotBlank())
    }
}

internal fun List<VisitDay>.dailyJson()=JSONArray().also { rows ->
    for(item in this) rows.put(JSONObject().put("day",item.day).put("symptoms",item.symptoms)
        .put("temperatureTenths",item.temperatureTenths).put("care",item.care))
}

internal fun JSONArray.visitDays()=List(length()) { i ->
    val row=getJSONObject(i)
    VisitDay(row.getLong("day"),row.getString("symptoms"),
        if(row.isNull("temperatureTenths")) null else row.getInt("temperatureTenths"),row.getString("care"))
}

@Entity(tableName = "visits")
data class Visit(@PrimaryKey val id: String, val day: Long, val note: String, val hospital: String = "",
    val department: String = "", val checks: List<String> = emptyList(), val result: String = "",
    val followUp: Long? = null, val reports: List<String> = emptyList(), val reportNames: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "0") val selfRecorded: Boolean = false,
    @ColumnInfo(defaultValue = "NULL") val temperatureTenths: Int? = null,
    @ColumnInfo(defaultValue = "'[]'") val diaryKeys: List<String> = emptyList(),
    @ColumnInfo(defaultValue = "NULL") val endDay: Long? = null,
    @ColumnInfo(defaultValue = "0") val ongoing: Boolean = false,
    @ColumnInfo(defaultValue = "'[]'") val daily: List<VisitDay> = emptyList()) {
    init {
        require(!ongoing || endDay==null)
        require(daily.all { it.day>=day && (ongoing || it.day<=(endDay ?: day)) })
        require(daily.zipWithNext().all { (a,b) -> a.day>b.day })
        if(endDay!=null) {
            require(endDay>day)
            java.time.LocalDate.ofEpochDay(endDay)
        }
    }

    fun through(today:java.time.LocalDate) = if(ongoing) today.toEpochDay() else endDay ?: day
    fun covers(date:java.time.LocalDate?,today:java.time.LocalDate=java.time.LocalDate.now()) =
        date!=null && date.toEpochDay() in day..through(today)

    fun withDay(item:VisitDay)=copy(daily=(daily.filterNot { it.day==item.day }+item).sortedByDescending { it.day })
}

val migrateVisitDays = object : Migration(34, 35) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE visits ADD COLUMN daily TEXT NOT NULL DEFAULT '[]'")
    }
}

val migrateOngoingVisits = object : Migration(33, 34) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE visits ADD COLUMN ongoing INTEGER NOT NULL DEFAULT 0")
    }
}

val migrateVisitLinks = object : Migration(32, 33) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE visits ADD COLUMN diaryKeys TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE visits ADD COLUMN endDay INTEGER DEFAULT NULL")
    }
}

val migrateHealthNotes = object : Migration(30, 31) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE visits ADD COLUMN selfRecorded INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE visits ADD COLUMN temperatureTenths INTEGER DEFAULT NULL")
    }
}

@Entity(tableName = "annual_dates")
data class AnnualDate(@PrimaryKey val id: String, val name: String, val month: Int, val day: Int,
    @ColumnInfo(defaultValue = "'letter'") val style: String = "letter",
    @ColumnInfo(defaultValue = "0") val lunar: Boolean = false)

val migrateAnnualCalendar = object : Migration(27, 28) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE annual_dates ADD COLUMN lunar INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE annual_dates SET lunar=1, style='letter' WHERE id='birthday' AND style='lunar-birthday'")
    }
}

val migrateAnniversaryStyle = object : Migration(22, 23) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE annual_dates ADD COLUMN style TEXT NOT NULL DEFAULT 'letter'")
    }
}

val migrateAnnualDates = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE annual_dates (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, month INTEGER NOT NULL, day INTEGER NOT NULL)")
    }
}

@Dao
interface PersonalDao {
    @Query("SELECT * FROM annual_dates ORDER BY month,day,name,id") fun dates(): Flow<List<AnnualDate>>
    @Query("SELECT * FROM annual_dates ORDER BY id") suspend fun allDates(): List<AnnualDate>
    @Query("SELECT * FROM annual_dates WHERE id=:id") suspend fun date(id: String): AnnualDate?
    @Upsert suspend fun save(date: AnnualDate)
    @Delete suspend fun remove(date: AnnualDate)
    @Query("SELECT * FROM people ORDER BY name,id") fun people(): Flow<List<Person>>
    @Query("SELECT * FROM visits ORDER BY day DESC,rowid DESC") fun visits(): Flow<List<Visit>>
    // Match Visit.covers, including both endpoints and only the elapsed part of an ongoing record.
    @Query("""SELECT * FROM visits WHERE day <= :date AND
        CASE WHEN ongoing=1 THEN :today ELSE COALESCE(endDay,day) END >= :date
        ORDER BY day DESC,rowid DESC""")
    fun visitsOn(date: Long, today: Long): Flow<List<Visit>>
    @Query("SELECT * FROM people ORDER BY id") suspend fun allPeople(): List<Person>
    @Query("SELECT * FROM visits ORDER BY id") suspend fun allVisits(): List<Visit>
    @Query("SELECT * FROM people WHERE id=:id") suspend fun person(id: String): Person?
    @Query("SELECT * FROM visits WHERE id=:id") suspend fun visit(id: String): Visit?
    @Query("UPDATE people SET avatar = :avatar WHERE id = :id") suspend fun setAvatar(id: String, avatar: String)
    @Upsert suspend fun save(person: Person)
    @Upsert suspend fun save(visit: Visit)
    @Delete suspend fun remove(person: Person)
    @Delete suspend fun remove(visit: Visit)
    @Transaction suspend fun linkRecords(id:String, keys:List<String>, mode:String) {
        require(mode=="见面" || mode=="提到")
        val p=requireNotNull(person(id))
        val batch=keys.toSet()
        save(p.copy(
            mentions=if(mode=="提到") (p.mentions+batch).distinct() else p.mentions-batch,
            meetings=if(mode=="见面") (p.meetings+batch).distinct() else p.meetings-batch,
            excluded=p.excluded-batch))
    }
    @Transaction suspend fun link(id: String, key: String, mode: String?, excludeMatch: Boolean = false) {
        val p = person(id) ?: return
        val mentions = p.mentions - key
        val meetings = p.meetings - key
        save(p.copy(mentions = if (mode == "提到") mentions + key else mentions,
            meetings = if (mode == "见面") meetings + key else meetings,
            excluded = if (excludeMatch && mode == null) (p.excluded + key).distinct() else p.excluded - key))
    }
}

val migratePersonExclusions = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE people ADD COLUMN excluded TEXT NOT NULL DEFAULT '[]'")
    }
}

val migratePersonalRecords = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE people (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL,
            aliases TEXT NOT NULL, relationship TEXT NOT NULL, mentions TEXT NOT NULL, meetings TEXT NOT NULL)""")
        db.execSQL("""CREATE TABLE visits (id TEXT NOT NULL PRIMARY KEY, day INTEGER NOT NULL, note TEXT NOT NULL,
            hospital TEXT NOT NULL, department TEXT NOT NULL, checks TEXT NOT NULL, result TEXT NOT NULL,
            followUp INTEGER, reports TEXT NOT NULL, reportNames TEXT NOT NULL)""")
    }
}

