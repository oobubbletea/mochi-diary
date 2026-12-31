package com.localdiary.android

import android.app.Instrumentation
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.LocalPhotos
import java.io.File
import com.localdiary.android.data.Visit
import com.localdiary.android.data.VisitDay
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyVisitLinks() = runBlocking {
    val db=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    try {
        val a=DiaryEntry("first",21000,1,"","河边看花")
        val b=DiaryEntry("second",20999,2,"","早起买菜")
        val body=Visit("home",21000,"休息",selfRecorded=true)
        val clinic=Visit("clinic",20999,"复查",diaryKeys=listOf("diary/second"),endDay=21002)
        val start=java.time.LocalDate.of(2026,12,30)
        val open=body.copy(day=start.toEpochDay(),ongoing=true)
        val today=start.plusDays(3)
        val first=VisitDay(start.toEpochDay(),"头晕",null,"休息")
        val later=VisitDay(today.toEpochDay(),"喉咙痛",375,"多喝水")
        val logged=open.withDay(first).withDay(later).withDay(first.copy(symptoms="鼻塞"))
        check(logged.daily.size==2 && logged.daily.first()==later)
        check(logged.summaryFor(today)=="喉咙痛 · 37.5 ℃ · 多喝水")
        check(logged.summaryFor(today.minusDays(1))==open.note)
        fun search(query: String, source: Visit = logged) =
            visitHits(listOf(source),VisitFilter.All,recordSearchTerms(query),today)
        check(search("1月2日 37.5").single().context!!.contains("喉咙痛"))
        check(search("12月30日 喉咙痛").isEmpty())
        check(search("1月2日 体温").single().context!!.contains("体温 37.5 ℃"))
        check(search("体温 37.5").single().context!!.contains("喉咙痛"))
        val twoReadings = logged.withDay(VisitDay(today.minusDays(1).toEpochDay(),"",371,""))
        check(search("体温 37.1",twoReadings).single().context!!.contains("体温 37.1 ℃"))
        check(search("1月2日 体温 37.1",twoReadings).isEmpty())
        val firstTemperature=twoReadings.copy(temperatureTenths=383,note="")
        check(search("1月2日 38.3",firstTemperature).isEmpty())
        val jan2=search("1月2日 体温",firstTemperature).single()
        check(jan2.displayDay==today.toEpochDay() && !jan2.showInitialTemperature && !jan2.title.contains("38.3"))
        check(search("12月30日 38.3",firstTemperature).single().showInitialTemperature)
        check(search("12月 30日 体温").isEmpty())
        check(search("2027年 1月 2日 体温").single().context!!.contains("37.5"))
        check(search("1月 31日").isEmpty())
        check(search("2026年 1月").isEmpty())
        check(search("12月 1月").isEmpty())
        check(search("12月 31日").single().visit==logged)
        check(search("1月31日",logged.copy(note="预约1月31日复查")).size==1)
        check(runCatching { logged.copy(ongoing=false,endDay=today.minusDays(1).toEpochDay()) }.isFailure)
        check(logged.archiveRow(emptyList()).visitRow()==logged)
        check(!body.archiveRow(emptyList()).has("daily"))
        check(open.covers(start,today) && open.covers(today,today))
        check(!open.covers(start.minusDays(1),today) && !open.covers(today.plusDays(1),today))
        check(open.covers(today.plusDays(1),today.plusDays(1)))
        check(visitHits(listOf(open),VisitFilter.All,recordSearchTerms("持续中 1月2日"),today).size==1)
        check(visitHits(listOf(open),VisitFilter.All,recordSearchTerms("1月3日"),today).isEmpty())
        check(!open.copy(ongoing=false,endDay=today.minusDays(1).toEpochDay()).covers(today,today))
        check(!body.archiveRow(emptyList()).has("ongoing"))
        check(runCatching { open.copy(endDay=today.toEpochDay()) }.isFailure)
        val span=body.copy(day=start.toEpochDay(),endDay=start.plusDays(5).toEpochDay())
        for(offset in -1L..6L) {
            val date=start.plusDays(offset)
            check(span.covers(date)==(offset in 0L..5L))
            check(visitHits(listOf(span),VisitFilter.All,recordSearchTerms(date.toString())).isNotEmpty()==span.covers(date))
        }
        check(visitHits(listOf(span),VisitFilter.All,recordSearchTerms("1月 休息")).size==1)
        check(visitHits(listOf(span),VisitFilter.All,recordSearchTerms("2月")).isEmpty())
        check(runCatching { span.archiveRow(emptyList()).put("endDay",span.day-1).visitRow() }.isFailure)
        db.commitDiary(null,a,emptyMap())
        db.commitDiary(null,b,emptyMap())
        db.commitVisit(null,body)
        db.commitVisit(null,clinic)
        check(body.archiveRow(emptyList()).visitRow()==body)
        val delta=DiaryLinks().toggleVisit("home",false).toggleVisit("clinic",false)
        check(delta.toggleVisit("home",false).toggleVisit("clinic",false).empty)
        check(DiaryLinks.read(delta.json())==delta)
        check(db.personal().visit("home")==body)
        repeat(2) { db.commitDiaryLinks(a.id,a.markdown,delta) }
        val linked=body.copy(diaryKeys=listOf("diary/first"))
        check(db.personal().visit("home")==linked && linked.archiveRow(emptyList()).visitRow()==linked)
        check(db.diaries().find(a.id)==a)
        check(db.personal().visit("clinic")==clinic.copy(diaryKeys=listOf("diary/second","diary/first")))
        check(runCatching { db.commitVisit(body,body.copy(note="过期编辑")) }.exceptionOrNull() is RecordChanged)
        db.commitVisit(linked,linked.copy(diaryKeys=listOf("diary/second")))
        db.commitDiaryLinks(a.id,a.markdown,DiaryLinks().toggleVisit("clinic",true))
        check(db.personal().visit("clinic")==clinic)
        db.trashEdited(b,900)
        check(db.diaries().activeIds().first()==listOf(a.id))
        check(runCatching { db.commitVisit(null,clinic.copy(id="missing")) }.exceptionOrNull() is RecordChanged)
        db.diaries().save(b)
        check(db.personal().visit("home")?.diaryKeys==listOf("diary/second"))
        val current=checkNotNull(db.personal().visit("home"))
        val log=VisitDay(current.day,"嗓子干",370,"休息")
        db.commitVisit(current,current.copy(ongoing=true).withDay(log))
        check(db.personal().visit("home")?.daily==listOf(log))
        val zip=File.createTempFile("visit-links",".zip",targetContext.cacheDir)
        val other=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
        try {
            val photos=LocalPhotos(targetContext)
            zip.outputStream().use { exportJournal(db,photos,it,draftSnapshot=emptyMap<String,String>()) }
            other.diaries().save(b.copy(markdown="另一篇日记"))
            other.personal().save(clinic)
            val conflict=readJournal(other,photos,zip,false).conflicts.single()
            val choices=mapOf(b.id to RestoreDecision(conflict.localVersion,conflict.backupVersion,RestoreChoice.Both))
            readJournal(other,photos,zip,true,choices)
            val copy=other.diaries().snapshot().single { it.markdown==b.markdown }
            check(other.personal().visit("home")?.diaryKeys==listOf("diary/"+copy.id))
            check(other.personal().visit("home")?.ongoing==true)
            check(other.personal().visit("home")?.daily==listOf(log))
            check(other.personal().visit("clinic")?.diaryKeys==listOf("diary/second","diary/"+copy.id))
            check(other.personal().visit("clinic")?.endDay==clinic.endDay)
            check(readJournal(other,photos,zip,true).total==0)
        } finally { other.close();zip.delete() }
        for(food in listOf(false,true)) {
            val quoted=DiaryPhotoLayout(listOf(""),emptyList()).insertMoment(0,0,"09:30","早餐",
                emptyList(),UUID.randomUUID(),sourceId="test /id",food=food).body
            check(quoted.citesMoment("test /id") && !quoted.citesMoment("早餐"))
        }
    } finally { db.close() }
}
