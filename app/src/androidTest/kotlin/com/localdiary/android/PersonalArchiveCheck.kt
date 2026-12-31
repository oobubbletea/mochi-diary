package com.localdiary.android

import com.localdiary.android.data.*
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipFile

internal suspend fun verifyPersonalArchive(root: File, photos: LocalPhotos, db: DiaryDatabase, dest: DiaryDatabase) {
    val dao = db.personal()
    val day = LocalDate.of(2026,12,6)
    val d = DiaryEntry("p-diary",day.toEpochDay(),0,"","和小夏去了公园")
    db.diaries().save(d)
    val p = Person("friend","夏夏",listOf("小夏"),"朋友")
    dao.save(p)
    val row = PersonRecord("diary/"+d.id,"日记",day,0,d.markdown)
    check(row.matches(p.aliases) && !row.matches(listOf(p.name)))
    val named=row.copy(key="thought/test",body="夏夏到了")
    val meal=row.copy(key="food/test",body="和小夏吃饭，小夏点了茶")
    val records=listOf(named,row,meal)
    check(groupPersonRecords(listOf(p),records).getValue(p.id).linked==records)
    val shared=Person("another","小夏")
    val conflict=groupPersonRecords(listOf(p,shared),records).getValue(p.id)
    check(conflict.linked==listOf(named) && conflict.ambiguous==listOf(row,meal))
    val previousYear = named.copy(key="diary/old", date=day.minusYears(1))
    val onlyMeeting = meal.copy(key="food/meeting", body="两杯拿铁")
    val classmate = Person("classmate","阿明",relationship="同学",mentions=listOf(onlyMeeting.key))
    val ranked = annualMentions(listOf(p.copy(meetings=listOf(onlyMeeting.key)), classmate),
        records + previousYear + onlyMeeting, day.year)
    check(ranked.map { it.records.size } == listOf(3,1))
    check(ranked.first().person.id == p.id && ranked.last().person.id == classmate.id)
    val tied = annualMentions(listOf(p.copy(excluded=listOf(named.key)), shared.copy(mentions=listOf(row.key)),
        classmate), records + onlyMeeting, day.year)
    check(tied.size == 2 && tied.all { it.records.size==1 })
    check(annualMentions(listOf(p), listOf(previousYear), day.year).isEmpty())
    val renamed=p.copy(aliases=listOf("小七"))
    check(groupPersonRecords(listOf(renamed),records).getValue(p.id).linked==listOf(named))
    dao.link(p.id,row.key,null,excludeMatch=true)
    check(groupPersonRecords(dao.allPeople(),records).getValue(p.id).linked==listOf(named,meal))
    dao.link(p.id,row.key,"提到")
    dao.link(p.id,row.key,"见面")
    val confirmed = requireNotNull(dao.person(p.id))
    check(confirmed.meetings == listOf(row.key) && confirmed.mentions.isEmpty())
    val bytes = "%PDF-test-original".toByteArray()
    val ref = bytes.inputStream().use(photos::importOriginal)
    val image = android.graphics.Bitmap.createBitmap(12,12,android.graphics.Bitmap.Config.ARGB_8888)
    val imageBytes = java.io.ByteArrayOutputStream().use {
        check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
        it.toByteArray()
    }
    image.recycle()
    val photo = imageBytes.inputStream().use(photos::importOriginal)
    val first = Visit("hospital",day.toEpochDay(),"临时去看看")
    dao.save(first)
    val visit = first.copy(checks=listOf("验光","眼压"),result="报告已出",reports=listOf(ref,photo),reportNames=listOf("检查.pdf","报告照片.png"))
    dao.save(visit)
    val backup = File(root,"personal.zip")
    backup.outputStream().use { exportJournal(db,photos,it) }
    check(inspectBackup(backup).attachments>=2)
    val expected = ArchiveCount(1,0,0,0,1,1,hasReading=true)
    check(readJournal(dest,photos,backup,false)==expected && dest.personal().allVisits().isEmpty())
    check(readJournal(dest,photos,backup,true)==expected && dest.personal().person(p.id)==confirmed)
    val v=requireNotNull(dest.personal().visit(visit.id))
    check(v.copy(reports=visit.reports)==visit && photos.original(v.reports.first()).readBytes().contentEquals(bytes))
    check(photos.original(v.reports[1]).readBytes().contentEquals(imageBytes) && photos.decode(v.reports[1],100)!=null)
    check(readJournal(dest,photos,backup,true)==ArchiveCount(0,0,0,3,hasReading=true))
    check(backupSignatures(listOf(d),emptyList(),listOf(p),listOf(first))!=backupSignatures(listOf(d),emptyList(),listOf(confirmed),listOf(visit)))
    val symptom = Visit("cold", day.toEpochDay(), "喉咙痛", result = "晚上好些了", selfRecorded = true, temperatureTenths = 378)
    val reading = symptom.copy(id = "temperature", note = "", result = "", temperatureTenths = 380)
    dao.save(symptom)
    dao.save(reading)
    backup.outputStream().use { exportJournal(db,photos,it) }
    check(readJournal(dest,photos,backup,true).visits == 2)
    check(dest.personal().visit("cold") == symptom && dest.personal().visit("temperature") == reading)
    check(readJournal(dest,photos,backup,true).total == 0)
    check(!visit.archiveRow(emptyList()).has("selfRecorded"))
    check(reading.healthSummary == "体温 38.0 ℃")
    check(bodyTemperatureTenths("37，8") == 378 && bodyTemperatureTenths("38") == 380)
    check(bodyTemperatureTenths("37.89") == null && bodyTemperatureTenths("abc") == null)
    backup.outputStream().use { exportJournal(db,photos,it,day.year) }
    ZipFile(backup).use {check(it.getEntry("personal.json")==null && it.entries().asSequence().none { e -> e.name.startsWith("reports/") })}
    dao.link(p.id,row.key,null)
    check(dao.person(p.id)?.meetings?.isEmpty()==true)
}


internal fun verifyConversationMentions() {
    val day = LocalDate.of(2026, 12, 10)
    val stamp = day.atTime(12, 0).atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()
    val friend = Person("summer", "林夏", listOf("小夏"))
    val chat = DiaryPhotoLayout.from("", emptyList(), emptyList()).writeConversation(
        0, 0, 0, java.util.UUID.randomUUID().toString(), listOf(ChatLine(false, "到啦")), "小夏").body
    val diary = DiaryEntry("chat", day.toEpochDay(), stamp, "", chat)
    val thought = Thought("walk", stamp, "Asia/Shanghai", "小夏和林夏是同一个人")
    val meal = thought.copy(id = "dinner", isFood = true, text = "和小夏拼桌")
    val rows = personRecords(listOf(diary, diary.copy(id = "repeat", markdown = "林夏来了" + chat + chat),
        diary.copy(id = "unknown", markdown = chat.replace("> 聊天对象：小夏\n", ""))),
        listOf(thought, meal, meal.copy(id = "alone", text = "今天自己吃")))
    val keys = setOf("diary/chat", "diary/repeat", "thought/walk", "food/dinner")
    val linked = groupPersonRecords(listOf(friend), rows).getValue(friend.id).linked
    check(linked.size == 4 && linked.map { it.key }.toSet() == keys)
    check(annualMentions(listOf(friend), rows, 2026).single().records == linked)
}
