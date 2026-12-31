package com.localdiary.android

import android.app.Instrumentation
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyDiaryWeather() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    val key = UUID.randomUUID().toString()
    val name = "weather-$key.db"
    val file = File.createTempFile("weather-", ".zip", app.cacheDir)
    val old = DiaryEntry(key, 20117L, 1738108800000L, "", "午后")
    val db = app.openDatabase(name)
    val restored = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        createHistoricalDatabase(app, name, 24) { sql ->
            sql.execSQL("INSERT INTO diary_entries(id,epochDay,createdAt,title,markdown) VALUES(?,?,?,?,?)",
                arrayOf(old.id, old.epochDay, old.createdAt, old.title, old.markdown))
        }
        check(db.diaries().find(key) == old)
        val hot = old.copy(weather = "sun+melt")
        check(DiaryWeather.label(hot.weather) == "晴天 · 热化了")
        check(old.asVersion(1).applyTo(hot) == old)
        check(hot.asVersion(2).applyTo(old) == hot)
        val rows=listOf(hot,hot.copy(id="b",weather="storm+melt"),hot.copy(id="c",weather="rain"),
            old.copy(id="d",epochDay=20118,weather="thunder"),old.copy(id="e",epochDay=20119))
        val report=weatherYear(rows)
        check(report.days==2 && report.rainDays==2 && report.counts["melt"]==1 && report.moment?.entry?.id=="b")
        check(weatherYear(listOf(hot,hot.copy(weather="storm"))).moment==null)
        check(weatherYear(emptyList()).moment==null)
        check(weatherYear(listOf(hot.copy(weather="cold+sun"))).moment!=null)
        val index=RecordSearchIndex(rows, emptyList(),emptyList(),emptyList())
        val f=SearchFilters(sky="storm", feel="melt")
        check(index.search("",f).single().record.key=="diary/b")
        check(index.search("热化了").size==2)
        check(index.search("",SearchFilters(feel="melt")).size==2)
        check(!f.forCategory(RecordKind.Food).active && !f.forCategory(RecordKind.Thought).active)
        val source=personRecords(listOf(old),emptyList()).single()
        val meeting=Person("person","朋友",meetings=listOf(source.key))
    val links=groupPersonRecords(listOf(meeting),listOf(source)).getValue(meeting.id)
    check(links.linked.single()==source && links.meetingOnly==setOf(source.key))
    check(annualMentions(listOf(meeting),listOf(source),source.date.year).isEmpty())
    val alsoNamed=meeting.copy(aliases=listOf("午后"))
    check(groupPersonRecords(listOf(alsoNamed),listOf(source)).getValue(meeting.id).meetingOnly.isEmpty())
    check(annualMentions(listOf(alsoNamed),listOf(source),source.date.year).single().records.single()==source)
    check(longUnseen(source,20147,null) && !longUnseen(source,20146,null))
        check(!longUnseen(source,20150,20122) && longUnseen(source,20150,20120))
        val friend=Person("birthday","小夏",birthday=229,metDay=12345)
        check(friend.archiveRow().personRow()==friend)
        check(Person("old","旧").archiveRow().personRow().birthday==null)
        db.personal().save(friend)
        db.diaries().save(hot)
        app.drafts.write(key, old.epochDay, old.markdown, emptyList(), emptyList(), null, weather = "melt")
        check(app.drafts.read(key)?.weatherCode() == "melt")
        app.drafts.write(key, old.epochDay, old.markdown, emptyList(), emptyList(), null)
        check(app.drafts.read(key)?.weatherCode() == null)
        file.outputStream().use { exportJournal(db, app.photos, it, draftSnapshot = emptyMap<String,String>()) }
        readJournal(restored, app.photos, file, true)
        check(restored.diaries().find(key) == hot)
        check(restored.personal().person(friend.id)==friend)
    } finally {
        app.drafts.clear(key)
        db.close()
        restored.close()
        targetContext.deleteDatabase(name)
        file.delete()
    }
}
