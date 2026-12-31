package com.localdiary.android

import android.app.Instrumentation
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.localdiary.android.data.DeletedRecord
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.Person
import com.localdiary.android.data.RecordComment
import com.localdiary.android.data.Thought
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

private fun verifyDraftSearchDetails() {
    val id = "66583c1f-283a-46b1-b7a6-e5bc20f43210"
    val pending = JSONObject().put("name","摄影小队")
        .put("members",listOf(ChatMember("private-person-id","小禾")).rosterJson())
        .put("lines",JSONArray().put(JSONArray().put(false).put("带上相机").put("private-person-id")))
    val snapshot = mapOf(
        "new-diary/work" to JSONObject().put("body", "海边"+"序".repeat(140)+"车票")
            .put("weather","storm+melt").put("moods",JSONArray(listOf("calm")))
            .put("photos",JSONArray(listOf("draft:$id"))).toString(),
        "chats/new-diary/work" to JSONObject().put("items",JSONObject().put("slot",pending)).toString(),
        "quick/mood" to """{"body":"追车","mood":"tired"}""",
        "moment/new-food/test" to """{"body":"","kind":"Drink","drink":"生椰拿铁","shop":"北门店","drinkTemperature":"LessIce","drinkSugar":"Three"}""",
        "moment/new-food/meal" to """{"body":"春卷","kind":"Meal","drinkTemperature":"LessIce"}""",
        "new-diary/legacy" to JSONObject().put("body", "x".repeat(63)+"🌙")
            .put("photos",JSONArray(listOf("content://unsafe/file"))).toString()
    )
    val rows = draftSummaries(snapshot, emptyMap())
    check(rows.size == 5)
    fun find(query: String) = matchingDrafts(rows, snapshot, query).single()
    val diary = find("大雨 热化了 平静 小禾 摄影小队 相机")
    check(diary.key == "new-diary/work" && diary.coverRef == "draft:$id")
    check("相机" in diary.preview && "小禾" in diary.detail)
    check("车票" in find("海边 车票").preview)
    check(find("好累").preview == "追车")
    val drink = find("咖啡 少冰 三分糖")
    check(drink.preview == "生椰拿铁" && "少冰 · 三分糖" in drink.detail && "咖啡" in drink.detail)
    check(find("少冰").key == drink.key)
    for (word in listOf("private-person-id", id, "unsafe", "LessIce"))
        check(matchingDrafts(rows,snapshot,word).isEmpty()) { word }
    val old = rows.single { it.key == "new-diary/legacy" }
    check(old.coverRef == null && old.preview == "x".repeat(63))
}

private fun verifyEditedMomentDrafts() {
    val photo = "65583c1f-283a-46b1-b7a6-e5bc20f43210"
    val newPhoto = "draft:65583c1f-283a-46b1-b7a6-e5bc20f43211"
    val note = Thought("walk", 0L, "Asia/Shanghai", "散步", latitude = 22.5, longitude = 114.0,
        placeName = "海边长廊", photos = listOf(photo))
    val order = note.copy(id = "tea", isFood = true, foodDetails = FoodDetails(FoodKind.Drink))
    val originals = listOf(note, order).associateBy { it.id }
    val food = JSONObject().put("body", "").put("kind", "Meal").put("shop", "南门店")
        .put("drink", "燕麦拿铁").put("nextOrder", "换成椰奶").put("drinkTemperature", "LessIce")
        .put("drinkSugar", "Three").put("photos", JSONArray(listOf(photo)))
    fun snapshot() = mapOf("moment/tea" to food.toString())
    val meal = snapshot()
    val rows = draftSummaries(meal, originals)
    check(rows.single().preview == "南门店" && rows.single().detail == "1 个附件")
    check(matchingDrafts(rows, meal, "南门店 海边长廊").single().coverRef == photo)
    for (hidden in listOf("燕麦拿铁", "椰奶", "少冰", "三分糖", "咖啡"))
        check(matchingDrafts(rows, meal, hidden).isEmpty()) { hidden }
    // Legacy edits inherit the type. Hiding fields must leave the original draft intact.
    food.remove("kind")
    val legacy = snapshot()
    val drinks = draftSummaries(legacy, originals)
    check(drinks.single().preview == "燕麦拿铁")
    check(matchingDrafts(drinks, legacy, "海边长廊 拿铁 椰奶 少冰").single().preview == "换成椰奶")

    val body = JSONObject().put("body", "晚霞").put("photos", JSONArray(listOf(photo)))
    fun find(place: String): List<DraftSummary> {
        val data = mapOf("moment/walk" to body.toString())
        return matchingDrafts(draftSummaries(data, originals), data, "晚霞 $place")
    }
    check(find("海边长廊").single().detail == "海边长廊 · 1 个附件")
    body.put("manualPlace", true)
    check(find("海边长廊").isEmpty())
    body.put("place", "东门")
    check(find("海边长廊").isEmpty() && find("东门").single().detail == "东门 · 1 个附件")
    body.remove("manualPlace")
    body.remove("place")
    body.put("source", photo)
    check(find("海边长廊").isEmpty())
    body.remove("source")
    body.put("photos", JSONArray(listOf(photo, newPhoto)))
    check(find("海边长廊").isEmpty())
    body.put("photos", JSONArray())
    check(find("海边长廊").single().coverRef == null)
}

private fun verifyArchiveDateTerms() {
    verifyDraftSearchDetails()
    verifyEditedMomentDrafts()
    // The display label omits the current year. Search still accepts the entire date.
    val feb = LocalDate.of(LocalDate.now().year, 2, 3)
    val dec = LocalDate.of(feb.year, 12, 13)
    val diary = DiaryEntry("feb", feb.toEpochDay(), 0L, "海边", "捡到贝壳")
    val winter = diary.copy(id = "dec", epochDay = dec.toEpochDay())
    val records = revisitRecords(listOf(diary, winter), emptyList())
    val drafts = listOf(DraftSummary("feb", feb, RecordKind.Diary, diary.markdown, 0),
        DraftSummary("dec", dec, RecordKind.Diary, winter.markdown, 0))
    val prefs = mapOf("feb" to JSONObject().put("body", "开头".repeat(80) + "藏在后面的车票")
        .put("place", "海边").toString())
    val trash = listOf(diary, winter).map {
        TrashPreview(DeletedRecord(it.id, "日记", it.markdown, emptyList(), 0L, epochDay = it.epochDay))
    }
    for (query in listOf("2月", "3日", "2/3", feb.toString(), "${feb.year}/2/3", "${feb.year}年02月03号",
            "${feb.year}年2月3日", "2月　贝壳", "贝壳 3号")) {
        check(matchingRevisitRecords(records, "全部", query).single().diary == diary) { query }
        check(matchingDrafts(drafts, prefs, query).single().key == "feb") { query }
        val terms = recordSearchTerms(query)
        check(trash.single { it.matches(terms) }.row.id == "feb") { query }
    }
    check(matchingRevisitRecords(records, "日记", "12月 海边").single().diary == winter)
    check(matchingRevisitRecords(records, "日记", "海边捡到").isEmpty())
    check(matchingRevisitRecords(records, "吃喝", "2月").isEmpty())
    check(matchingRevisitRecords(records, "全部", "${feb.year - 1}年2月3日").isEmpty())
    check(matchingDrafts(drafts, prefs, "2月 车票").single().preview.contains("车票"))
    check(matchingDrafts(drafts, prefs, "日记 2月 海边 车票").single().key == "feb")
    check(matchingDrafts(drafts, prefs, "12月 海边").isEmpty())
    check(trash.single { it.matches(recordSearchTerms("日记 12月")) }.row.id == "dec")
    val stamp = feb.atTime(0, 15).atZone(ZoneId.of("Asia/Tokyo"))
    val note = TrashPreview(DeletedRecord("note", "碎碎念", "回家", emptyList(), 0L,
        createdAt = stamp.toInstant().toEpochMilli(), zoneId = stamp.zone.id))
    check(note.matches(recordSearchTerms("碎碎念 2月3日")))
    check(!note.matches(recordSearchTerms("2月2日")))
    val undated = TrashPreview(DeletedRecord("note", "人物", "小叶", emptyList(), stamp.toInstant().toEpochMilli()))
    check(!undated.matches(recordSearchTerms("2月")) && undated.matches(recordSearchTerms("小叶")))
    val plan = winter.copy(markdown = "2月要去看花。")
    check(matchingRevisitRecords(revisitRecords(listOf(plan), emptyList()), "全部", "2月 看花").single().diary == plan)
}

internal fun Instrumentation.verifyTimelineDays(show: (@Composable () -> Unit) -> Unit, tap: (String) -> Unit) {
    verifyArchiveDateTerms()
    val day = LocalDate.of(2027, 12, 31)
    val tomorrow = day.plusDays(1)
    val zone = ZoneId.systemDefault()
    fun at(date: LocalDate, hour: Int, place: ZoneId = zone) =
        date.atTime(hour, 0).atZone(place).toInstant().toEpochMilli()

    // The two moments run in the opposite order by instant and by displayed clock.
    val morning = Thought("walk", at(day, 8, ZoneId.of("Pacific/Honolulu")), "Pacific/Honolulu", "小叶散步")
    val tea = Thought("tea", at(day, 10, ZoneId.of("Asia/Tokyo")), "Asia/Tokyo", "小叶喝茶", isFood = true)
    val night = DiaryEntry("night", day.toEpochDay(), at(tomorrow, 1), "", "小叶守岁")
    val filled = night.copy(id = "filled", createdAt = at(day.plusDays(3), 9), markdown = "小叶补写")
    val first = night.copy(id = "new", epochDay = tomorrow.toEpochDay(), createdAt = at(tomorrow, 2), markdown = "小叶看日出")
    val diaries = listOf(first, night, filled)
    val expected = listOf("thought/walk", "diary/filled", "food/tea", "diary/night", "diary/new")
    val timeline = calendarRecords(diaries, listOf(morning), listOf(tea))
    check(timeline.toSortedMap().values.flatten().map { it.sourceKey } == expected)
    val records = revisitRecords(diaries, listOf(tea, morning))
    val friend = Person("leaf", "小叶")
    val shared = groupPersonRecords(listOf(friend), records.map { it.source }).getValue(friend.id)
    check(shared.linked.map { it.key } == expected.reversed())
    check(records.single { it.diary == night }.topicTime(zone) == "次日 01:00")
    for (kind in listOf("topic", "wish")) {
        val row = Keepsake(kind, kind, "跨年", recordKeys = expected.reversed() + "diary/missing")
        check(collectionRecords(row, records).map { it.source.key } == expected)
    }

    // Only one day is eligible after filtering. Its comments belong to two different older records.
    val prior = RecordComment("before", day.atTime(15, 0).atZone(zone).toString(), "旧留言")
    val followup = RecordComment("after", tomorrow.atTime(3, 0).atZone(zone).toString(), "守岁的留言")
    val reply = RecordComment("reply", tomorrow.atTime(4, 0).atZone(zone).toString(), "散步的留言")
    val opened = mutableListOf<Triple<String, Boolean, SearchFocus?>>()
    show {
        RevisitScreen("随便翻翻",
            listOf(first, night.copy(createdAt = at(day, 12), comments = listOf(prior, followup))),
            listOf(morning.copy(comments = listOf(reply))),
            open = { id, diary -> opened.add(Triple(id, diary, null)) },
            back = {},
            jumpTo = { id, diary, focus -> opened.add(Triple(id, diary, focus)) })
    }
    tap("所有年份")
    tap("2028年")
    tap("抽一天")
    tap(first.markdown)
    tap(followup.text)
    tap(reply.text)
    runOnMainSync {}
    check(opened == listOf(
        Triple(first.id, true, null),
        Triple(night.id, true, SearchFocus(-2, 0, "", message = 1,
            commentTarget = CommentTarget("diary/" + night.id, followup.id))),
        Triple(morning.id, false, SearchFocus(-2, 0, "", message = 0,
            commentTarget = CommentTarget("thought/" + morning.id, reply.id)))
    )) { opened.toString() }
    verifyUnseenDayReturn(show, tap)
}

private fun Instrumentation.verifyUnseenDayReturn(show: (@Composable () -> Unit) -> Unit, tap: (String) -> Unit) {
    val today = LocalDate.now()
    val rows = listOf(60L, 61L).map { age ->
        val date = today.minusDays(age)
        DiaryEntry(UUID.randomUUID().toString(), date.toEpochDay(),
            date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), "", "抽到的旧日记")
    }
    val history = targetContext.getSharedPreferences("recent-reading-days", 0)
    val opened = mutableListOf<String>()
    val reading = mutableStateOf(false)
    try {
        show {
            val screens = rememberSaveableStateHolder()
            if (reading.value) {
                TextButton({ reading.value = false }) { Text("回到抽中的日子") }
            } else screens.SaveableStateProvider("profile") {
                RevisitScreen("随便翻翻", rows, emptyList(), open = { id, diary ->
                    check(diary)
                    opened += id
                    history.edit().putLong("diary/$id", today.toEpochDay()).apply()
                    reading.value = true
                }, back = {})
            }
        }
        tap("很久没看")
        tap("抽一天")
        tap("抽到的旧日记")
        tap("回到抽中的日子")
        tap("再抽一天") // The first date left the pool. Exactly one other date remains.
        tap("抽到的旧日记")
        tap("回到抽中的日子")
        tap("上个抽到的日子") // Neither date qualifies for a new draw now.
        tap("抽到的旧日记")
        runOnMainSync {
            check(opened.size == 3 && opened[0] != opened[1] && opened[0] == opened[2])
        }
    } finally {
        val cleanup = history.edit()
        rows.forEach { cleanup.remove("diary/${it.id}") }
        cleanup.apply()
    }
}
