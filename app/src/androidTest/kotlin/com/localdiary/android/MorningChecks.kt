package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.setContent
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.UUID

internal fun Instrumentation.verifyFlowerCalendar() {
    val app=targetContext.applicationContext as DiaryApplication
    check(inkOnPaper(android.graphics.Color.WHITE) != android.graphics.Color.WHITE)
    check(inkOnPaper(0xff91b4d3.toInt()) == 0xff91b4d3.toInt())
    val tints=listOf(0xff92b1b9,0xffe9bd8c,0xffe1a3a4,0xffadbea2,0xffa9a5c2,0xffb09194,0xfff3c673)
    for ((stamp,rows) in listOf("2027-12" to 5, "2027-02" to 4, "2027-08" to 6, "2028-02" to 5)) {
        val date=java.time.YearMonth.parse(stamp)
        val grid=FlowerGrid(date)
        check(grid.rows == rows)
        val days=1..date.lengthOfMonth()
        check(days.map { grid.x(it) to grid.y(it) }.distinct().size == date.lengthOfMonth())
        check(days.all { grid.x(it) in 70f..1010f && grid.y(it) in 390f..1250f })
        val picked=when(stamp) {
            "2027-02" -> listOf(3)
            "2027-12" -> listOf(2,3,6,8,10,14,17,19,20,23,25,28,30)
            else -> days.toList()
        }
        val inks=picked.mapIndexed { i,n -> date.atDay(n) to tints[i%tints.size].toInt() }.toMap()
        val palette=if(stamp=="2027-02") inks.mapValues { android.graphics.Color.WHITE } else inks
        val picture=flowerPrint(grid,palette)
        check(picture.width==1080 && picture.height==1440)
        val again=flowerPrint(grid, palette + (date.atEndOfMonth().plusDays(1) to 0xff343456.toInt()))
        check(picture.sameAs(again))
        again.recycle()
        java.io.File(app.cacheDir,"flowers-$stamp.png").outputStream().use {
            check(picture.compress(Bitmap.CompressFormat.PNG,100,it))
        }
        picture.recycle()
    }
}

internal fun Instrumentation.verifyIncomingDrafts() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    val store = app.drafts
    val keys = mutableSetOf<String>()
    val photo = ByteArrayOutputStream().use { bytes ->
        val b = Bitmap.createBitmap(76, 82, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xff8eabbc.toInt())
        b.compress(Bitmap.CompressFormat.PNG, 100, bytes)
        b.recycle()
        app.photos.importOriginal(bytes.toByteArray().inputStream())
    }
    var activity: MainActivity? = null
    fun body(text: String) = JSONObject().put("body", text).put("photos", JSONArray())
        .put("manualPlace",true).put("lat",22.6).put("lon",114.0).put("place","公园")
    try {
        val day = LocalDate.now().toEpochDay()
        val diary = "new-diary/" + UUID.randomUUID()
        keys.add(diary)
        store.write(diary, day, "没写完", emptyList(), emptyList(), null)
        store.enterEditor(diary)
        store.enterEditor(diary)
        store.leaveEditor(diary)
        check(diary in store.newKeysForDay(day) && diary !in store.availableDiaryKeys(day))
        store.leaveEditor(diary)
        check(diary in store.availableDiaryKeys(day))
        for (kind in listOf(RecordKind.Thought, RecordKind.Food)) {
            val key = freshMomentKey(kind).also(keys::add)
            store.writeMoment(key, body("今天的海"))
            suspend fun publish(before: Pair<String?, String?>, photos: List<String>) =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    store.publishPhotoDraft(kind, key, before, photos, null,
                        com.localdiary.android.data.PhotoCapture(), UUID.randomUUID().toString()).key()
                }
            val before = store.rawDraft(key)
            val first = app.photos.stageDraftPhotos(listOf(photo))
            check(publish(before, first) == key)
            check(store.read(key)!!.getString("body") == "今天的海")
            val seen = store.rawDraft(key)
            val second = app.photos.stageDraftPhotos(listOf(photo))
            store.writeMoment(key, body("晚潮").put("photos", JSONArray(first)))
            val other = publish(seen, second).also(keys::add)
            check(other != key && store.read(other)!!.strings("photos") == second)
            check(store.read(key)!!.strings("photos") == first && store.read(key)!!.getString("body") == "晚潮")
            check(app.photos.isImage(second.single()) && app.photos.isImage(first.single()))
            check(!store.read(other)!!.has("body"))
            store.clear(other)
            check(app.photos.isImage(first.single()))
            val prior = store.rawDraft(key)
            store.clear(key)
            val last = app.photos.stageDraftPhotos(listOf(photo))
            val fresh = publish(prior, last).also(keys::add)
            check(fresh != key && store.read(key) == null && store.read(fresh)!!.strings("photos") == last)
        }
        val open = freshMomentKey(RecordKind.Thought).also(keys::add)
        store.writeMoment(open, body("还在写"))
        val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        activity = screen
        val opened = java.util.concurrent.CountDownLatch(1)
        runOnMainSync {
            screen.setContent { WarmTheme {
                QuickThoughtComposer(app.maps, emptyList(), app.photos, false, null, 30, null, {},
                    { _,_,_,_,_,_,_ -> }, {}, quickKey = open)
                androidx.compose.runtime.SideEffect { opened.countDown() }
            } }
        }
        check(opened.await(5, java.util.concurrent.TimeUnit.SECONDS)) { "Composer did not enter composition" }
        val model = PhotoShareModel()
        runOnMainSync {
            check(store.isEditing(open))
            check(store.unfinished(RecordKind.Thought).none { it.key == open })
            model.choose(RecordKind.Thought, listOf(photo), open, app)
        }
        val start = SystemClock.elapsedRealtime()
        while (model.loading && SystemClock.elapsedRealtime() - start < 10000) SystemClock.sleep(40)
        val shared = checkNotNull(model.entry?.momentKey) { model.error.orEmpty() }.also(keys::add)
        check(open != shared)
        store.writeMoment(open, body("写完了"))
        check(app.photos.isImage(store.read(shared)!!.strings("photos").single()))
        // An idle message queue can precede the frame which disposes the composer.
        val disposed = java.util.concurrent.CountDownLatch(1)
        runOnMainSync {
            screen.setContent { androidx.compose.runtime.SideEffect { disposed.countDown() } }
        }
        check(disposed.await(5, java.util.concurrent.TimeUnit.SECONDS)) { "Composer did not leave composition" }
        runOnMainSync {
            check(!store.isEditing(open))
            check(store.unfinished(RecordKind.Thought).any { it.key == open })
            check(store.read(open)?.getString("body") == "写完了")
        }
    } finally {
        runOnMainSync { activity?.finish() }
        waitForIdleSync()
        keys.forEach { store.leaveEditor(it); store.clear(it) }
        app.photos.remove(photo)
    }
}
