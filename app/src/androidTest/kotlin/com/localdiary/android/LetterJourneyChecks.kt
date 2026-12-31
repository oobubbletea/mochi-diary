package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.room.Room
import com.localdiary.android.data.AnnualDate
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Keepsake
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Only synthetic letters, replies and diary entries in an isolated, in-memory database. */
internal fun Instrumentation.verifyLetterJourney() {
    val app = targetContext.applicationContext as DiaryApplication
    val today = LocalDate.now()
    val spring = AnnualDate("home", "一起回家", 1, 1, "suitcase", true)
    val winter = LocalDate.of(2026, 12, 31)
    val springDay = LocalDate.of(2027, 2, 6)
    val eve = AnnualDate("first", "初遇", 12, 31, "stars")
    val shortcuts = letterDates(winter, null, listOf(spring, eve, spring.copy(id="again")))
    check(shortcuts.count { it.date == springDay } == 1)
    check(shortcuts.first { it.date == springDay }.icon == spring.annualIcon())
    check(shortcuts.single { it.date == winter.plusYears(1) }.label == eve.name)
    check(shortcuts.zipWithNext().all { (a,b) -> a.date < b.date } && shortcuts.first().date > winter)
    val birthday = AnnualDate(birthdayId, "我的生日", 1, 1)
    check(letterDates(winter,birthday,listOf(birthday)).single { it.date == winter.plusDays(1) }.label == "下个生日")
    val special = today.plusDays(3)
    val stamp = checkNotNull(targetContext.getDrawable(spring.annualIcon()))
    fun image(pose:Pose,time:Float,marked:Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(280,248,Bitmap.Config.ARGB_8888)
        MochiArtist().paint(android.graphics.Canvas(bitmap),280f,248f,pose,time,letterSeal=if(marked)stamp else null)
        return bitmap
    }
    for ((pose,time) in listOf(Pose.Seal to 1f, Pose.Seal to 4.6f, Pose.Read to 4.6f)) {
        val plain = image(pose,time,false)
        val stamped = image(pose,time,true)
        var diff=0
        for (y in 0 until stamped.height) for (x in 0 until stamped.width) {
            if (plain.getPixel(x,y)==stamped.getPixel(x,y)) continue
            check(x in 105..173 && y in 156..224) { "Seal escaped the envelope at $x,$y" }
            diff++
        }
        check(if (time==1f) diff==0 else diff>400)
        plain.recycle()
        stamped.recycle()
    }
    val occasion = AnnualDate("beach-day", "初次看海", special.monthValue, special.dayOfMonth, "camera")
    val day = today.minusYears(1)
    val then = day.atTime(17, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val diary = DiaryEntry("beach", day.toEpochDay(), then, "", "小禾在沙滩上捡到一颗橘色的石头。")
    val old = Keepsake("first", "letter", "海风还有点咸",
        "明年的今天，还会和小禾去海边吗？", recordKeys = listOf("diary/beach"),
        createdAt = then, epochDay = today.toEpochDay())
    val earlier = Keepsake("first-answer", "reply", old.id, "去了。我们还找到了去年的小摊。", createdAt = System.currentTimeMillis() - 10000)
    val note = "还记得那颗橘色的小石头吗？"
    val response = "小禾把石头送给我了。"
    val active = mutableStateOf(old)
    val simulatedDay = mutableStateOf(today)
    fun find(n: Node?, label: String): Node? {
        if (n == null) return null
        if (n.text?.contains(label) == true || n.contentDescription?.contains(label) == true) return n
        for (i in 0 until n.childCount) find(n.getChild(i), label)?.let { return it }
        return null
    }
    fun await(label: String): Node {
        repeat(240) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow?.takeIf { it.packageName?.toString() == targetContext.packageName }, label)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing letter control $label")
    }
    fun hidden(vararg labels: String) {
        uiAutomation.clearCache()
        val root = checkNotNull(uiAutomation.rootInActiveWindow)
        for (label in labels) check(find(root, label) == null) { "Unexpected text $label" }
    }
    fun tap(label: String) {
        var n = await(label)
        while (!n.isClickable) n = n.parent ?: error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(380)
    }
    fun enter(label: String, value: String) {
        var n = await(label)
        while (!n.isEditable) n = n.parent ?: error("Not editable $label")
        check(n.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
        SystemClock.sleep(300)
    }
    fun shot(tag: String) {
        SystemClock.sleep(500)
        uiAutomation.clearCache()
        check(uiAutomation.rootInActiveWindow?.packageName?.toString() == targetContext.packageName)
        val bitmap = checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir, "ease-letter-$tag.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }
    fun crossMidnight(text: String) {
        await(text)
        runOnMainSync { simulatedDay.value = today.minusDays(1) }
        await("信还在路上")
        hidden(old.title, old.note, earlier.note, text, "保存回信", "封好这封信", "删除信件")
        tap("取消")
        await("还没保存")
        tap("继续编辑")
        await("信还在路上")
        runOnMainSync { simulatedDay.value = today }
        await(text)
    }
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        runBlocking {
            db.diaries().save(diary)
            db.personal().save(occasion)
            db.keepsakes().save(old)
            db.keepsakes().save(earlier)
        }
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    val date = simulatedDay.value
                    val clock = remember(date) {
                        JournalClock(emptyFlow()) { date.atTime(12, 0).atZone(ZoneId.systemDefault()) }
                    }
                    CompositionLocalProvider(LocalAnnualDatabase provides db, LocalJournalClock provides clock) {
                        val rows by remember { db.keepsakes().observe() }.collectAsState(initial = emptyList())
                        ReadLetter(app, active.value, rows, visit = {}) {}
                    }
                }
            }
        }
        await("重读这篇日记")
        await(earlier.note)
        shot("read")
        tap("再寄一封")
        await("附上原日记")
        await(old.title)
        hidden(old.note, earlier.note)
        tap("拆信日期")
        await("初次看海")
        shot("dates")
        tap("初次看海")
        await(special.format(fullDateFormat))
        // The suggested title alone is not an edit.
        tap("返回")
        await("写回信")
        tap("再寄一封")
        enter("见字如面，", note)
        crossMidnight(note)
        shot("again")
        tap("封好这封信")
        await("重读这篇日记")
        tap("写回信")
        enter("那时候的我，你好。", response)
        crossMidnight(response)
        tap("保存回信")
        await(response)
        val future = runBlocking {
            val all = db.keepsakes().snapshot()
            check(all.size == 4 && old in all && earlier in all)
            check(all.single { it.note == response }.let { it.kind == "reply" && it.title == old.id })
            all.single { it.id != old.id && it.kind == "letter" }.also {
                check(it.title == old.title && it.note == note && it.recordKeys == old.recordKeys)
                check(it.epochDay == today.plusYears(1).toEpochDay())
            }
        }
        runOnMainSync { active.value = future }
        await("信还在路上")
        hidden(future.title, note, response, "再寄一封", "写回信", "重读这篇日记")
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    CompositionLocalProvider(LocalAnnualDatabase provides db) {
                        SendDiaryLetter(diary) { error("Changing the selected day dismissed the letter") }
                    }
                }
            }
        }
        tap("初次看海")
        await("寄出日记")
        await(special.format(fullDateFormat))
        SystemClock.sleep(4550)
        shot("seal")
        tap("拆信日期")
        await("明天")
        await("${special.year}年${special.monthValue}月")
        uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        await("寄出日记")
        await(special.format(fullDateFormat))
        // The same saved editor state can survive both sides of the commit.
        // Hold only the first lookup of each restoration. Retry reads the
        // isolated Room database through the same transaction as the app.
        var nextFailure: CompletableDeferred<Unit>? = null
        val probe: suspend (DiaryDatabase, String) -> Boolean = { database, id ->
            check(database === db)
            nextFailure?.let { gate ->
                nextFailure = null
                gate.await()
                throw java.io.IOException("Simulated letter lookup failure")
            }
            letterWasSent(database,id)
        }
        fun failLookup(text: String, restore: () -> Unit) {
            val gate = CompletableDeferred<Unit>()
            runOnMainSync {
                nextFailure = gate
                restore()
            }
            try {
                await("正在核对寄信状态")
                hidden(text,"见字如面","那时候的我，你好。","写回信","封好这封信","保存回信")
                uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                // The indeterminate progress bar schedules a frame repeatedly.
                // Wait for back dispatch and the visible state instead of idle.
                SystemClock.sleep(420)
                await("正在核对寄信状态")
            } finally { gate.complete(Unit) }
            await("暂时无法核对寄信状态")
            hidden(text,"封好这封信","保存回信")
        }
        fun keepAndRetry(text: String) {
            tap("返回")
            await("还没保存")
            hidden(text)
            tap("继续编辑")
            await("暂时无法核对寄信状态")
            tap("重试")
        }
        val phase = mutableStateOf(0)
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    val holder = rememberSaveableStateHolder()
                    val step = phase.value
                    if (step%2==0) holder.SaveableStateProvider("unsent") {
                        ComposeLetter(db,today,newId="draft-$step",checkSent=probe) { phase.value=5 }
                    } else androidx.compose.material3.Text("信箱 $step")
                }
            }
        }
        val keptText = "要藏起来的那句话"
        enter("见字如面",keptText)
        for (step in listOf(1,3)) {
            runOnMainSync { phase.value=step }
            await("信箱 $step")
            if(step==3) runBlocking {
                db.sealLetter("draft-0","旧信封",keptText,special.toEpochDay(),null,false)
            }
            failLookup(keptText) { phase.value=step+1 }
            keepAndRetry(keptText)
            if(step==1) await(keptText) else {
                await("信箱 5")
                hidden(keptText,"封好这封信")
            }
        }
        val replyStep = mutableStateOf(0)
        val pending = "海边的小摊今年还在。"
        runOnMainSync {
            screen.setContent {
                WarmTheme {
                    val holder = rememberSaveableStateHolder()
                    val step = replyStep.value
                    if (step%2==0) holder.SaveableStateProvider("answer") {
                        CompositionLocalProvider(LocalAnnualDatabase provides db) {
                            val rows by remember { db.keepsakes().observe() }.collectAsState(initial = emptyList())
                            ReadLetter(app,old,rows,today=today,newReplyId={"answer-$step"},checkSent=probe) {}
                        }
                    } else androidx.compose.material3.Text("信箱 $step")
                }
            }
        }
        tap("写回信")
        enter("那时候的我，你好。",pending)
        for (step in listOf(1,3)) {
            runOnMainSync { replyStep.value=step }
            await("信箱 $step")
            if (step==3) runBlocking { db.saveLetterReply(old,pending,today,"answer-0") }
            failLookup(pending) { replyStep.value=step+1 }
            keepAndRetry(pending)
            await(pending)
            if(step==1) await("保存回信") else {
                await("写回信")
                hidden("保存回信","那时候的我，你好。")
            }
        }
        val abandoned = "这一封先不回了。"
        tap("写回信")
        enter("那时候的我，你好。",abandoned)
        runOnMainSync { replyStep.value=5 }
        await("信箱 5")
        failLookup(abandoned) { replyStep.value=6 }
        tap("返回")
        tap("放弃修改")
        await("写回信")
        hidden(abandoned,"保存回信")
        runOnMainSync { screen.setContent {} }
        runBlocking {
            check(db.keepsakes().find("answer-4") == null)
            check(db.keepsakes().snapshot().single { it.note==pending }.id=="answer-0")
            db.keepsakes().delete("answer-0")
            check(db.keepsakes().snapshot().single { it.note==keptText }.id=="draft-0")
            val later = today.plusDays(2).toEpochDay()
            suspend fun rejected(op: suspend () -> Any) {
                val before = db.keepsakes().snapshot()
                val error = runCatching { op() }.exceptionOrNull()
                check(error is IllegalStateException || error is IllegalArgumentException)
                check(before == db.keepsakes().snapshot())
            }
            rejected { db.sealLetter(old.id, "", note, later, old, true) }
            rejected { db.sealLetter("early", "", note, later, future, true) }
            rejected { db.sealLetter("stale", "", note, later, future.copy(epochDay = today.toEpochDay()), true) }
            rejected { db.saveLetterReply(future, response) }
            rejected { db.sealLetter("today", "", note, today.toEpochDay(), old, true) }
            db.recycle(future)
            val removed = db.trash().observe().first().single()
            check(!removed.preview.contains(future.title) && !removed.preview.contains(future.note))
            val legacy = removed.copy(preview = future.title)
            check(db.trash().protectLetter(legacy, today).preview == removed.preview)
            check(db.trash().protectLetter(legacy, today.plusYears(1)).preview == future.title)
            check(db.restorePersonal(removed) == "已恢复信件")
            check(db.keepsakes().find(future.id) == future)
            db.diaries().save(diary.copy(deletedAt = System.currentTimeMillis()))
            rejected { db.sealLetter("gone", "", note, later, old, true) }
            db.sealLetter("alone", "新信", note, later, old, false)
            check(db.keepsakes().find("alone")?.recordKeys == emptyList<String>())
            db.recycle(old)
            rejected { db.saveLetterReply(old, response) }
            rejected { db.sealLetter("orphan", "", note, later, old, false) }
            check(db.keepsakes().find(future.id) == future)
            val trash = db.trash().observe().first()
            val letter = trash.single { it.kind == "信件" }
            val removedDiary = trash.single { it.id == diary.id && it.kind == "日记" }
            check(letter.preview == old.title)
            check(db.restorePersonal(letter) == "已恢复信件")
            check(db.trash().observe().first() == listOf(removedDiary))
            check(db.keepsakes().snapshot().count { it.kind == "reply" && it.title == old.id } == 2)
        }
    } finally {
        runOnMainSync { screen.finish() }
        waitForIdleSync()
        db.close()
    }
}
