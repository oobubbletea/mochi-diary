package com.localdiary.android

import android.app.Instrumentation
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.time.LocalDate

internal suspend fun Instrumentation.verifyRecordFollowups() {
    val app = targetContext.applicationContext as DiaryApplication
    app.database.diaries().snapshot() // Also opens the installed database through its upgrade path.
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val dest = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val archive = File.createTempFile("followups-", ".zip", targetContext.cacheDir)
    try {
        val sunday = LocalDate.of(2026, 12, 6)
        val diary = DiaryEntry("flowers", sunday.toEpochDay(), 1000, "", "买了一束花", latitude = 22.5, longitude = 114.0)
        val thought = Thought("pink", 1000, "Asia/Shanghai", "挑了粉色")
        val drink = thought.copy(id = "tea", isFood = true, foodDetails = FoodDetails(FoodKind.Drink,"山茶","桂花乌龙","三分糖，少冰"))
        db.diaries().save(diary)
        db.thoughts().save(thought)
        db.thoughts().save(drink)
        val comment = RecordComment("petals", "2026-12-09T11:30+08:00[Asia/Shanghai]", "花开了")
        db.appendComment(diary.id, true, comment)
        db.appendComment(diary.id, true, comment)
        db.appendComment(thought.id, false, comment.copy(id = "later"))
        check(runCatching { db.appendComment(drink.id, false, comment) }.isFailure)
        val entry = db.diaries().find(diary.id)!!
        val note = db.thoughts().find(thought.id)!!
        check(entry.comments.single() == comment && entry.markdown == diary.markdown && note.text == thought.text)
        val day = comment.time().toLocalDate()
        val timeline = calendarRecords(listOf(entry), listOf(note), listOf(drink)).getValue(day)
        check(timeline.filterIsInstance<CalendarRecord.Later>().map { it.parent.id }.toSet() == setOf(diary.id,thought.id))
        val otherShop = drink.copy(id = "other", createdAt = 1001, foodDetails = drink.foodDetails.copy(shopName = "另一家店"))
        check(previousOrder(listOf(drink,otherShop),"山茶"," 桂花乌龙 ",null,2000) == "三分糖，少冰")
        check(previousOrder(listOf(drink),"另一家店","桂花乌龙",null,2000) == null)
        check(previousOrder(listOf(drink),"山茶","桂花乌龙","tea",2000) == null)
        val before = entry.mapRecord()!!
        val sameDay = before.copy(date = day)
        check(lastPlaceRecord(listOf(sameDay,before),day) == before)
        check(lastPlaceRecord(listOf(sameDay),day) == sameDay)
        archive.outputStream().use { exportJournal(db, app.photos, it, draftSnapshot = emptyMap<String,String>()) }
        readJournal(dest, app.photos, archive, true)
        check(dest.diaries().find(diary.id) == entry && dest.thoughts().find(thought.id) == note && dest.thoughts().find(drink.id) == drink)
        dest.thoughts().save(thought)
        dest.thoughts().save(drink.copy(foodDetails = drink.foodDetails.copy(nextOrder = "")))
        readJournal(dest, app.photos, archive, true)
        check(dest.thoughts().find(thought.id) == note && dest.thoughts().find(drink.id) == drink)
        check(readJournal(dest, app.photos, archive, true).skipped == 3)

        // Editing/deleting a comment must preserve its timestamp, adjacent comments and newer body.
        val second=comment.copy(id="second",text="又开了一朵")
        db.appendComment(diary.id,true,second)
        db.diaries().save(db.diaries().find(diary.id)!!.copy(markdown="刚补写的正文"))
        db.changeComment(diary.id,true,comment.id," 花开得更好了 ")
        val edited=db.diaries().find(diary.id)!!
        check(edited.markdown=="刚补写的正文")
        check(edited.comments==listOf(comment.copy(text="花开得更好了"),second))
        db.changeComment(thought.id,false,"later","留下了花瓣")
        check(db.thoughts().find(thought.id)!!.comments.single()==comment.copy(id="later",text="留下了花瓣"))
        check(runCatching {db.changeComment(diary.id,true,comment.id," ")}.isFailure)
        check(runCatching {db.changeComment(drink.id,false,comment.id,"不应写入吃喝")}.isFailure)
        db.changeComment(diary.id,true,comment.id,null)
        db.changeComment(diary.id,true,comment.id,null) // Idempotent delete.
        check(db.diaries().find(diary.id)!!.comments==listOf(second))
        check(runCatching {db.changeComment(diary.id,true,comment.id,"不能复活删除的评论")}.isFailure)
        db.changeComment(thought.id,false,"later",null)
        check(db.thoughts().find(thought.id)!!.comments.isEmpty())
        db.diaries().save(db.diaries().find(diary.id)!!.copy(deletedAt=1234L))
        check(runCatching {db.changeComment(diary.id,true,second.id,"不能修改回收站记录")}.isFailure)
    } finally { archive.delete(); db.close(); dest.close() }
}
