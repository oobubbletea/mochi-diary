package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Keepsake
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking

private fun Bundle.parceled(): Bundle {
    val parcel = Parcel.obtain()
    try {
        parcel.writeBundle(this)
        check(parcel.dataSize() < 2048)
        parcel.setDataPosition(0)
        return checkNotNull(parcel.readBundle())
    } finally { parcel.recycle() }
}

internal fun Instrumentation.verifyLongWriting() {
    val owner = "favorite/diary/first"
    val original = "只想选出其中一句。"
    val draft = TextFieldValue("海边🍊".repeat(150_000), TextRange(34, 4))
    val cache = LongTextStore()
    val state = LongTextState(original).apply { field = draft }
    val saved = cache.save(owner, state).parceled()
    check(!saved.containsKey("text"))
    check(cache.restore("favorite/diary/second", saved, "另一篇").run { unavailable && value == "另一篇" })
    val rotated = cache.restore(owner, saved, original)
    check(!rotated.unavailable && rotated.field == draft)

    val cold = LongTextStore()
    val lost = cold.restore(owner, saved, original)
    check(lost.unavailable && lost.value == original)
    lost.field = lost.field.copy(selection = TextRange(2))
    check(lost.unavailable)
    check(cold.restore(owner, cold.save(owner, lost).parceled(), original).unavailable)
    lost.acknowledge()
    check(!lost.unavailable && lost.value == original)
    val rewrite = cold.restore("reply", cache.save("reply", rotated).parceled(), "")
    check(rewrite.unavailable && rewrite.value.isEmpty())
    rewrite.value = "新的回信"
    check(!rewrite.unavailable)
    val short = cold.save("reply", rewrite).parceled()
    check(LongTextStore().restore("reply", short, "").value == rewrite.value)

    // The source text is already in the database. A long unchanged title or
    // excerpt needs neither a second copy nor a warning after process death.
    val untouched = LongTextState(draft.text, draft.selection)
    val baseline = cache.save(owner, untouched).parceled()
    check(cold.restore(owner, baseline, draft.text).run { !unavailable && field == draft })
    check(cold.restore(owner, baseline, original).unavailable)
    verifyWritingTabs(draft)

    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    try {
        runBlocking {
            val today = LocalDate.now()
            val parent = Keepsake("letter", "letter", "原信", "已送达", epochDay = today.toEpochDay())
            val later = today.plusDays(1).toEpochDay()
            val note = "想告诉你，".repeat(3000)
            db.keepsakes().save(parent)
            repeat(2) {
                db.sealLetter("next", "信封", note, later, parent, false, today)
                check(db.saveLetterReply(parent, note, today, "reply") == "reply")
            }
            check(db.keepsakes().snapshot().size == 3)
            check(runCatching { db.saveLetterReply(parent, "其他内容", today, "reply") }.isFailure)
            check(runCatching { db.sealLetter("next", "", "别的信", later, parent, false, today) }.isFailure)
            check(db.keepsakes().find("next")?.note == note && db.keepsakes().find("reply")?.note == note)
            val updated = parent.copy(note = "原信已变")
            check(updated.letterVersion() != parent.letterVersion())
            db.keepsakes().save(updated)
            check(runCatching { db.saveLetterReply(parent, note, today, "stale") }.isFailure)
            check(db.keepsakes().find("stale") == null)
        }
    } finally { db.close() }
}

// Simulate leaving a tab without destroying its Activity, then returning.
private fun Instrumentation.verifyWritingTabs(draft: TextFieldValue) {
    val screen = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val page = mutableIntStateOf(0)
    val rendered = List(3) { CountDownLatch(1) }
    lateinit var field: LongTextState
    try {
        runOnMainSync {
            screen.setContent {
                val holder = rememberSaveableStateHolder()
                val step = page.intValue
                if (step != 1) holder.SaveableStateProvider("letters") {
                    val current = rememberLongText("letter/editor")
                    SideEffect { field = current }
                }
                SideEffect { rendered[step].countDown() }
            }
        }
        check(rendered[0].await(5, TimeUnit.SECONDS))
        runOnMainSync { field.field = draft; page.intValue = 1 }
        check(rendered[1].await(5, TimeUnit.SECONDS))
        runOnMainSync { page.intValue = 2 }
        check(rendered[2].await(5, TimeUnit.SECONDS))
        check(!field.unavailable && field.field == draft)
    } finally { runOnMainSync { screen.finish() } }
}
