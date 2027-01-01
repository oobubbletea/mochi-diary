package com.localdiary.android

import androidx.room.Room
import com.localdiary.android.data.*
import java.io.File
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun checkThoughtChatStorage(app: DiaryApplication): Thought = runBlocking {
    fun id() = UUID.randomUUID().toString()
    val friend = ChatMember(id(), "小禾")
    val chat = DiaryPhotoLayout(listOf(""), emptyList()).writeConversation(0, 0, 0, id(),
        listOf(ChatLine(false,"去海边吗", friend), ChatLine(true,"我五分钟就到"), ChatLine(false,"等你呀",friend)),
        "周末散步","微信", listOf(friend,ChatMember(id(),"小风"))).body
    val second = DiaryPhotoLayout(listOf(chat), emptyList()).writeConversation(0,chat.length,chat.length,id(),
        listOf(ChatLine(false,"慢点走"))).body
    check(second.validThoughtDialogue() && second.thoughtChats().size == 2)
    check(!("text" + chat).validThoughtDialogue())
    val replacement = id()
    check(second.relinkThoughtDialogue { if (it == friend.id) replacement else it }.chatPersonIds() == setOf(replacement))
    val row = Thought(id(),System.currentTimeMillis(),ZoneId.systemDefault().id,"",dialogue = chat)
    val record = revisitRecords(emptyList(),listOf(row)).single()
    check(record.source.chatIds == setOf(friend.id) && record.excerpt.isEmpty())
    val withText = revisitRecords(emptyList(),listOf(row.copy(text="周末"))).single()
    for (include in listOf(false,true)) {
        val options = StoryOptions(chats=include)
        val story = app.storyHtml(listOf(withText),options)
        try {
            for (text in listOf(story.file.readText(),StoryRowReview(options).body(withText))) {
                check("周末" in text && ("等你呀" in text) == include)
                check("小禾" !in text && friend.id !in text)
            }
        } finally { story.discard() }
    }
    fun store() = Room.inMemoryDatabaseBuilder(app, DiaryDatabase::class.java).build()
    val from = store()
    val to = store()
    val file = File.createTempFile("chat",".zip",app.cacheDir)
    try {
        from.thoughts().save(row)
        file.outputStream().use { exportJournal(from,app.photos,it,draftSnapshot=emptyMap<String,String>()) }
        readJournal(to,app.photos,file,true)
        check(to.thoughts().find(row.id)?.dialogue == chat)
    } finally {
        from.close()
        to.close()
        file.delete()
    }
    row
}
