package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.json.JSONArray

internal fun Instrumentation.verifyReviewData()=runBlocking {
    val app=targetContext.applicationContext as DiaryApplication
    val root=File(app.cacheDir,"review-"+UUID.randomUUID()).apply{mkdirs()}
    val ctx=object:ContextWrapper(app){
        override fun getFilesDir()=root
        override fun getSharedPreferences(name:String,mode:Int)=app.getSharedPreferences(root.name+name,mode)
    }
    val photos=LocalPhotos(ctx)
    val db=Room.inMemoryDatabaseBuilder(ctx,DiaryDatabase::class.java).build()
    val local=Room.inMemoryDatabaseBuilder(ctx,DiaryDatabase::class.java).build()
    val file=File(root,"preview.zip")
    val drafts=DiaryDrafts(photos)
    val now=System.currentTimeMillis()
    val day=LocalDate.now().toEpochDay()
    try {
        // With identical letters, choosing to keep two attached diaries also
        // separates their replies. No redundant choice can override that split.
        val source=Room.inMemoryDatabaseBuilder(ctx,DiaryDatabase::class.java).build()
        val destination=Room.inMemoryDatabaseBuilder(ctx,DiaryDatabase::class.java).build()
        try {
            val entry=DiaryEntry("harbour",day,now,"","回程坐船")
            val letter=Keepsake("mail","letter","信封","海风",recordKeys=listOf("diary/harbour"),epochDay=day)
            val reply=Keepsake("answer","reply",letter.id,"再坐一次")
            source.diaries().save(entry)
            destination.diaries().save(entry.copy(markdown="回程坐车"))
            source.keepsakes().save(letter)
            destination.keepsakes().save(letter)
            source.keepsakes().save(reply)
            destination.keepsakes().save(reply.copy(note="想念海风"))
            file.outputStream().use { exportJournal(source,photos,it) }
            val snapshot=readJournal(destination,photos,file,false)
            val options=snapshot.visibleConflicts(mapOf(entry.id to RestoreChoice.Backup))
            check(options.size==2 && options.single { it.id=="kept/answer" }.linkedReply)
            val diaryOnly=snapshot.visibleConflicts(mapOf(entry.id to RestoreChoice.Both)).single()
            check(diaryOnly.id==entry.id)
            readJournal(destination,photos,file,true,mapOf(entry.id to
                RestoreDecision(diaryOnly.localVersion,diaryOnly.backupVersion,RestoreChoice.Both)))
            val rows=destination.keepsakes().snapshot()
            val other=rows.single { it.kind=="letter" && it.id!=letter.id }
            check(rows.size==4 && other.recordKeys.single()!="diary/harbour")
            check(rows.single { it.title==other.id }.note==reply.note)
            check(rows.single { it.title==letter.id }.note=="想念海风")
            val repeated=readJournal(destination,photos,file,false)
            check(repeated.conflicts.isEmpty() && repeated.total==0)
            destination.recycle(letter)
            val removed=destination.trash().expired(Long.MAX_VALUE).single()
            repeat(2) {
                val review=readJournal(destination,photos,file,false)
                check(review.total==0 && review.conflicts.isEmpty())
                check(readJournal(destination,photos,file,true).total==0)
                check(destination.keepsakes().snapshot().size==2)
            }
            check(destination.restorePersonal(removed).startsWith("已恢复"))
            check(destination.keepsakes().snapshot().toSet()==rows.toSet())
        } finally {
            source.close()
            destination.close()
        }
        val note=Thought("n",now,"Asia/Shanghai","海边的晚风")
        val food=note.copy(id="f",text="冰的",isFood=true,foodDetails=FoodDetails(FoodKind.Drink,"海边","拿铁"))
        val friend=Person("p","小夏",aliases=listOf("夏夏"),mentions=listOf("thought/n"))
        val visit=Visit("v",day,"复查",reports=listOf(photos.importOriginal("report".byteInputStream())),reportNames=listOf("report.pdf"))
        val date=AnnualDate("date","纪念日",5,1)
        val wish=Keepsake("w","wish","看海",recordKeys=listOf("food/f"),completedAt=now)
        val letter=Keepsake("l","letter","未来","还记得吗",epochDay=day)
        val reply=Keepsake("r","reply","l","当然")
        db.thoughts().save(note);db.thoughts().save(food)
        db.personal().save(friend);db.personal().save(visit);db.personal().save(date)
        listOf(wish,letter,reply).forEach{db.keepsakes().save(it)}
        fun draft(s:String)=JSONObject().put("body",s).put("photos",JSONArray())
        drafts.writeMoment("quick",draft("旧的碎碎念"))
        val fresh=freshMomentKey(RecordKind.Thought)
        drafts.writeMoment(fresh,draft("另起一条"))
        drafts.writeMoment(freshMomentKey(RecordKind.Food),draft("饭"))
        check(drafts.unfinished(RecordKind.Food).size==1 && drafts.unfinished(RecordKind.Thought).size==2)
        file.outputStream().use{exportJournal(db,photos,it,draftSnapshot=mapOf("quick" to draft("备份草稿").toString()))}
        local.thoughts().save(note.copy(text="不同"));local.thoughts().save(food.copy(text="热的"))
        local.personal().save(friend.copy(aliases=emptyList()))
        local.personal().save(visit.copy(note="另一份",reports=emptyList(),reportNames=emptyList()))
        local.personal().save(date.copy(month=6))
        local.keepsakes().save(wish.copy(completedAt=null));local.keepsakes().save(letter.copy(note="第二封"))
        suspend fun preview()=readJournal(local,photos,file,false)
        // The old device had already opened this letter. On this one its delivery
        // is still tomorrow. Neither version of the letter or reply may be exposed.
        local.keepsakes().save(letter.copy(title="密封信",note="第二封",epochDay=day+1))
        local.keepsakes().save(reply.copy(note="没忘记"))
        val snapshot=preview()
        val letterPair=snapshot.conflicts.filter { it.id=="kept/l" || it.id=="kept/r" }
        check(letterPair.size==2)
        check(snapshot.visibleConflicts(mapOf("kept/l" to RestoreChoice.Both)).none { it.id=="kept/r" })
        check(snapshot.visibleConflicts(mapOf("kept/l" to RestoreChoice.Local)).any { it.id=="kept/r" })
        letterPair.forEach { conflict ->
            listOf(conflict.localPreview,conflict.backupPreview).forEach { label ->
                check(label.contains("字") && listOf(letter.title,letter.note,reply.note,"密封信","第二封","没忘记").none { it in label })
            }
        }
        val decisions = snapshot.visibleConflicts(mapOf("kept/l" to RestoreChoice.Both)).associate {
            val mode = if (it.id=="kept/l") RestoreChoice.Both else RestoreChoice.Local
            it.id to RestoreDecision(it.localVersion,it.backupVersion,mode)
        }
        readJournal(local,photos,file,true,decisions)
        val pair = local.keepsakes().snapshot()
        val secondLetter = pair.single { it.kind=="letter" && it.id!=letter.id }
        val secondReply = pair.single { it.kind=="reply" && it.id!=reply.id }
        check(secondReply.title==secondLetter.id && secondReply.note==reply.note)
        check(pair.single { it.id==reply.id }.note=="没忘记")
        check(preview().conflicts.none { it.id=="kept/l" || it.id=="kept/r" })
        local.keepsakes().delete(secondReply.id)
        // Older releases split a conflicting reply using the regular copy ID.
        val legacyReplyId=restoreCopyId("kept/r",letterPair.single{it.id=="kept/r"}.backupVersion,0)
        local.keepsakes().save(secondReply.copy(id=legacyReplyId))
        val legacyPreview=preview()
        check(legacyPreview.keepsakes==0 && legacyPreview.conflicts.none{it.id=="kept/r" || it.id=="kept/l"})
        local.keepsakes().delete(legacyReplyId)
        local.keepsakes().delete(secondLetter.id)
        local.keepsakes().save(letter.copy(note="第二封"))
        local.keepsakes().delete(reply.id)
        val first=preview()
        check(first.conflicts.size==8 && first.keepsakes==1){"first: "+first.description()+first.conflicts.map{it.id}}
        fun options(mode:RestoreChoice)=first.conflicts.associate{it.id to RestoreDecision(it.localVersion,it.backupVersion,mode)}
        local.thoughts().save(note.copy(text="临时变化"))
        check(runCatching{readJournal(local,photos,file,true,options(RestoreChoice.Backup))}.isFailure)
        local.thoughts().save(note.copy(text="不同"))
        val result=readJournal(local,photos,file,true,options(RestoreChoice.Both))
        check(result.total==9) {result.description()}
        val savedWish=local.keepsakes().snapshot().single{it.kind=="wish" && it.completedAt!=null}
        check(savedWish.recordKeys.single()!="food/f")
        check(local.personal().allPeople().single{it.id!="p"}.mentions.single()!="thought/n")
        val received=local.keepsakes().snapshot().single{it.kind=="letter"&&it.id!="l"}
        check(local.keepsakes().find("r")!!.title==received.id)
        check(drafts.unfinished(RecordKind.Thought).size==3 && drafts.read("quick")!!.getString("body")=="旧的碎碎念")
        val again=preview()
        check(again.total==0 && again.conflicts.isEmpty() && again.skipped==9){"repeat: "+again.description()+again.conflicts.map{it.id}}
        local.recycle(received)
        check(local.keepsakes().find("r")==null)
        val savedVisit=local.personal().allVisits().single{it.id!="v"}
        local.recycle(savedVisit);local.recycle(friend);local.recycle(wish);local.recycle(date)
        val trash=local.trash().expired(Long.MAX_VALUE)
        check(trash.size==5)
        for(item in trash)check(local.restorePersonal(item).startsWith("已恢复"))
        check(local.keepsakes().find("r")!!.title==received.id)
        check(photos.original(local.personal().visit(savedVisit.id)!!.reports.single()).readText()=="report")
        local.recycle(savedVisit)
        local.purgeExpired(photos,now+retentionMillis+60000)
        check(!photos.original(savedVisit.reports.single()).exists())
        check(photos.original(visit.reports.single()).exists())
        val second=preview()
        check(second.conflicts.single().id=="visit/v")
        val conflict=second.conflicts.single()
        fun choose(mode:RestoreChoice)=mapOf(conflict.id to RestoreDecision(conflict.localVersion,conflict.backupVersion,mode))
        check(readJournal(local,photos,file,true,choose(RestoreChoice.Local)).skipped==9)
        check(readJournal(local,photos,file,true,choose(RestoreChoice.Backup)).total==1)
        check(local.personal().visit("v")!!.note=="复查")

        // A copied parent should extend unchanged links once, without another conflict on reimport.
        val shared=friend.copy(id="p2",name="小禾")
        val topic=Keepsake("t","topic","海边",recordKeys=listOf("thought/n","food/f"))
        for(database in listOf(db,local)){
            database.personal().save(shared)
            database.keepsakes().save(topic)
        }
        file.outputStream().use{exportJournal(db,photos,it,draftSnapshot=emptyMap<String,String>())}
        check(preview().conflicts.isEmpty())
        readJournal(local,photos,file,true)
        check(local.personal().person("p2")!!.mentions.size==2)
        check(local.keepsakes().find("t")!!.recordKeys.size==4)
        check(preview().let {it.total==0 && it.conflicts.isEmpty()})

        val photoKey="new-diary/z"
        val chatKey="new-diary/a"
        drafts.writeMoment(photoKey,draft("").put("day",day).put("photos",JSONArray(listOf("one","two"))))
        drafts.saveConversation(chatKey,day,"new-chat",ChatDraft("小乔","微信",emptyList(),"嗨",false))
        val last=JSONObject(photos.draftPreferences.getString(photoKey,null)!!).put("updatedAt",now+60000)
        photos.draftPreferences.edit().putString(photoKey,last.toString()).apply()
        val choices=drafts.diaryChoices(drafts.newKeysForDay(day))
        check(choices.map{it.preview}==listOf("2 个附件","与小乔的对话"))
        drafts.clear(chatKey);drafts.clear(photoKey)
        val legacyKey = "quick/without-images"
        val legacy = JSONObject().put("body","只写了几个字").toString()
        photos.draftPreferences.edit().putString(legacyKey,legacy).apply()
        check(drafts.read(legacyKey)!!.strings("photos").isEmpty())
        file.outputStream().use { exportJournal(db, photos, it, draftSnapshot=mapOf(legacyKey to legacy)) }
        drafts.clear(legacyKey)
        check(readJournal(local,photos,file,true).drafts==1)
        check(drafts.read(legacyKey)!!.getString("body")=="只写了几个字")
        check(preview().conflicts.isEmpty())
        val samples = listOf(CalendarRecord.Moment(note.copy(photos=listOf("audio","audio","a","b"))))
        val checked = mutableListOf<String>()
        check(calendarImages(samples,true) { checked.add(it);it!="audio" }==listOf("a"))
        check(checked==listOf("audio","a"))
        check(calendarImages(samples,false) { it!="audio" }==listOf("a","b"))
        val baseline=backupSignatures(emptyList(),listOf(note,food),listOf(friend),listOf(visit),listOf(date))
        val baselineJson=JSONObject(baseline)
        check(changedRecords(baseline,baselineJson)==0)
        check(changedRecords(baseline-"moment/n",baselineJson)==1)
        check(changedRecords(emptyMap(),baselineJson)==5)
        val mealKey=freshMomentKey(RecordKind.Food)
        val meal=draft("一起去吃饭").put("kind","Meal").put("added",JSONArray(listOf("p")))
        file.outputStream().use{exportJournal(db,photos,it,draftSnapshot=mapOf(mealKey to meal.toString()))}
        check(readJournal(local,photos,file,true).drafts==1)
        val mappedFriend=local.personal().allPeople().single{it.id!="p"&&it.id!="p2"}
        check(drafts.read(mealKey)!!.strings("added")==listOf(mappedFriend.id))
        val repeated=preview()
        check(repeated.total==0 && repeated.conflicts.isEmpty()) { "remapped draft: "+repeated.conflicts.map{it.id} }
        // The last draft referencing a staged file owns its cleanup, even after restore.
        val ref = photos.restoreDraftPhoto(UUID.randomUUID().toString(), 3) { "abc".byteInputStream() }
        val retained = photos.readableFile(ref)
        val a = freshMomentKey(RecordKind.Thought)
        val b = freshMomentKey(RecordKind.Food)
        fun withPhoto() = draft("一起去看海").put("photos", JSONArray(listOf(ref))).put("source",ref)
        drafts.writeMoment(a,withPhoto())
        drafts.writeMoment(b,withPhoto())
        drafts.writeMoment(b,withPhoto().put("photos",JSONArray()))
        check(!drafts.read(b)!!.has("source") && retained.readText()=="abc")
        check(prepareDraftExport(photos, mapOf(a to drafts.read(a).toString(), b to drafts.read(b).toString())).missing==0)
        drafts.writeMoment(a,draft("只留下文字"))
        check(!retained.exists() && drafts.read(a)!!.getString("body")=="只留下文字")

        val month = java.time.YearMonth.of(2037,1)
        val east = java.time.Instant.parse("2036-12-31T10:01:00Z").toEpochMilli()
        val west = java.time.Instant.parse("2037-02-01T09:59:00Z").toEpochMilli()
        val firstNote = note.copy(id="early",createdAt=east,zoneId="+14:00")
        val lastDrink = food.copy(id="late",createdAt=west,zoneId="-10:00")
        listOf(firstNote,lastDrink,firstNote.copy(id="old",zoneId="UTC"),lastDrink.copy(id="later",zoneId="UTC"),
            lastDrink.copy(id="trashed",deletedAt=now)).forEach { db.thoughts().save(it) }
        check(db.thoughts().widgetMonth(month).map { it.id }==listOf("early","late"))
        val jan = month.atDay(1).toEpochDay()
        val cover=Keepsake("jan","cover","封面",epochDay=jan)
        listOf(cover,cover.copy(id="feb",epochDay=jan+31),cover.copy(id="other",kind="letter")).forEach { db.keepsakes().save(it) }
        check(db.keepsakes().coversBetween(jan,jan+31)==listOf(cover))
    } finally{
        db.close();local.close()
        for(name in listOf("diary-drafts","draft-attachment-sources","attachment-images"))app.deleteSharedPreferences(root.name+name)
        root.deleteRecursively()
    }
}
