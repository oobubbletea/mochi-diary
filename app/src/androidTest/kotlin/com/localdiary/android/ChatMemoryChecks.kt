package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.graphics.Color
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.LocalPhotos
import com.localdiary.android.data.Person
import kotlinx.coroutines.runBlocking
import java.util.UUID

internal fun Instrumentation.verifyChatMemory() = runBlocking {
    val namespace="chat-memory-"+UUID.randomUUID()
    val isolated=object:ContextWrapper(targetContext){
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(namespace,mode)
    }
    val files=LocalPhotos(isolated)
    val drafts=DiaryDrafts(files)
    val db=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    try {
        fun avatar(color:Int)=checkNotNull(ChatAvatarKey.fromGrid(IntArray(100){if(it%2==0)color else Color.WHITE}))
        val key=avatar(Color.BLUE)
        val other=avatar(Color.RED)
        val a=Person(UUID.randomUUID().toString(),"夏天")
        val b=Person(UUID.randomUUID().toString(),"冬天")
        val alice=ChatMember(a.id,a.name)
        val bob=ChatMember(b.id,b.name)
        val dao=db.personal()
        dao.save(a)
        dao.save(b)
        val first=UUID.randomUUID().toString()
        val second=UUID.randomUUID().toString()
        fun body(slot:String,member:ChatMember)=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(
            0,0,0,slot,listOf(ChatLine(false,"今天见",member))).body
        val text=body(first,alice)+body(second,bob)
        val learn=ChatHints(mapOf(a.id to "Summer"),mapOf(a.id to key.encode()))
        val clash=ChatHints(mapOf(b.id to " summer "),mapOf(b.id to key.encode()))
        val links=DiaryLinks(chats=mapOf(first to learn,second to clash))
        db.commitDiaryLinks("test",text,links)
        check(dao.person(a.id)==a && dao.person(b.id)==b)
        db.commitDiaryLinks("test",body(first,ChatMember("guest:1",a.name)),links)
        check(dao.person(a.id)==a)
        dao.link(a.id,"diary/test",null,excludeMatch=true)
        db.commitDiaryLinks("test",body(first,alice),links)
        check(dao.person(a.id)==a.copy(excluded=listOf("diary/test")))
        dao.link(a.id,"diary/test",null)

        // Shared avatar and shared label must not silently lend each other an identity.
        val source=ScanSpeaker("夏天",null,listOf(0),key)
        val scan=ChatScan(emptyList(),listOf(source,ScanSpeaker("冬天",null,listOf(1),key)))
        check(scan.suggestions(listOf(a,b)).all{it==null})
        check(scan.newAvatar(0,listOf(a,b),alice,emptyMap())==null)
        val owner=b.copy(chatAvatars=listOf(other.encode()))
        val same=scan.copy(speakers=listOf(source,ScanSpeaker("夏天",null,listOf(1),other)))
        check(same.suggestions(listOf(a,owner)).all{it==null})

        // A removed conversation doesn't block learning from the surviving one.
        db.commitDiaryLinks("test",body(first,alice),links)
        val known=a.copy(aliases=listOf("Summer"),chatAvatars=listOf(key.encode()))
        check(dao.person(a.id)==known)
        val anonymous=scan.copy(speakers=listOf(source.copy(nick=null)))
        check(anonymous.newAvatar(0,listOf(known,b),bob,emptyMap())==null)
        db.rememberChatAliases(emptyList(),listOf(b.id to key))
        check(dao.person(b.id)==b)
        check(anonymous.suggestions(listOf(known.copy(name="新名字"),b)).single()?.name=="新名字")

        val pending=ChatHints(mapOf(a.id to "summer",b.id to "Winter"),
            mapOf(a.id to key.encode().replace(key.day.toString(),key.day.minusDays(1).toString()),b.id to other.encode()))
        val staged=DiaryLinks(chats=mapOf(first to pending),wish="day")
        val record="new-diary/"+UUID.randomUUID()
        val lines=listOf(ChatLine(false,"summer",alice),ChatLine(false,"好",bob))
        val draft=ChatDraft("朋友","河边",lines,"还没说完",false,listOf(alice,bob),a.id,pending)
        drafts.write(record,1L,text,emptyList(),emptyList(),null,links=staged)
        drafts.saveConversation(record,1L,"draft",draft)
        val before=checkNotNull(drafts.read(record))
        val renamed=a.copy(name="新名字")
        dao.save(renamed)
        runOnMainSync { files.draftPreferences.forgetChatMemory(known,renamed) }
        val keep=ChatHints(mapOf(b.id to "Winter"),mapOf(b.id to other.encode()))
        check(pending==keep) // active editor or undo
        check(drafts.conversation(record,"draft")==draft.copy(hints=keep))
        val after=checkNotNull(drafts.read(record))
        check(after.getString("body")==text && after.getLong("updatedAt")==before.getLong("updatedAt"))
        check(DiaryLinks.read(after.getJSONObject("links"))==DiaryLinks(chats=mapOf(first to keep),wish="day"))
        db.commitDiaryLinks("test",text,staged)
        check(dao.person(a.id)==renamed && anonymous.suggestions(dao.allPeople()).single()==null)
        val again=DiaryLinks(chats=mapOf(first to ChatHints(mapOf(a.id to "Summer"))))
        db.commitDiaryLinks("test",text,again)
        check(dao.person(a.id)==renamed.copy(aliases=listOf("Summer")))
        dao.remove(renamed)
        db.commitDiaryLinks("test",text,again)
        check(dao.person(a.id)==null)
        Unit
    } finally {
        db.close()
        targetContext.deleteSharedPreferences(namespace)
    }
}
