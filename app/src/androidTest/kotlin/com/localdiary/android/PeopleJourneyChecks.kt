package com.localdiary.android

import android.app.Instrumentation
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.localdiary.android.data.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Exercise only fixtures and callbacks. Opening the editor must carry both the date and the friend. */
internal fun Instrumentation.verifyPeopleJourney(show:(@Composable ()->Unit)->Unit,click:(String)->Unit,
    shot:(String)->Unit,await:(String)->Node) {
    val today=LocalDate.now()
    val visit=today.minusDays(2)
    val plans=visit.minusDays(3)
    val zone=ZoneId.of("Asia/Shanghai")
    val morning=visit.atTime(10,25).atZone(zone).toInstant().toEpochMilli()
    val friend=Person("leaf","林禾",listOf("小禾"),"朋友",meetings=listOf("food/tea"),
        avatar=AvatarLook(AvatarTint.SAGE,AvatarFace.SMILING,AvatarTrim.FLOWER).encode())
    val quote=ChatLine(false,"周末去花市吗？",ChatMember(friend.id,friend.name))
    val message=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,UUID.randomUUID().toString(),
        listOf(quote,ChatLine(true,"走，买点洋桔梗。")),"林禾","微信")
    val diary=DiaryEntry("chat",plans.toEpochDay(),
        plans.plusDays(1).atTime(1,15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),"",message.body)
    val note=Thought("walk",morning+3600000,zone.id,"小禾挑了一把还没开的洋桔梗。")
    val tea=Thought("tea",morning,zone.id,"坐在窗边等花市开门。",true,FoodDetails(FoodKind.Drink,"巷口咖啡","燕麦拿铁"))
    val unrelated=note.copy(id="solo",text="回家忘了浇花。")
    val moments=listOf(note,tea,unrelated)
    val rows=personRecords(listOf(diary),moments)
    val match=groupPersonRecords(listOf(friend),rows).getValue(friend.id)
    val data=sharedDays(friend,match.linked,listOf(diary.copy(photos=listOf("photo"))),
        moments.map { it.copy(photos=listOf("photo")) },today)
    check(data.sources.keys.toList()==listOf("thought/walk","food/tea","diary/chat"))
    check(data.last==visit && data.sources.getValue("diary/chat").nextDay)
    check(data.quotes==mapOf("diary/chat" to ("林禾："+quote.text)))
    check(data.sources.getValue("food/tea").time==java.time.LocalTime.of(10,25))
    check(data.pictures==listOf("photo") && data.photoSources.getValue("photo").sourceKey=="thought/walk")
    var start:RecordStart?=null
    var opened:String?=null
    val actions=RecordShortcuts({start=it},{},{},{},lazy{emptyList()},lazy{emptyMap()})
    fun tap(label:String){click(label);runOnMainSync {}}
    show { CompositionLocalProvider(LocalShortcuts provides actions) {
        PersonDetail(friend,rows,match,listOf(diary),moments,{},{},{opened=it.key},{_,_->})
    }}
    await("共同记录 · 3")
    await("11:25")
    shot("people-timeline")
    tap(note.text)
    check(opened=="thought/walk")
    tap(visit.compactDate())
    await("那天的我们")
    await(note.text)
    shot("people-day")
    tap(plans.compactDate())
    await("林禾："+quote.text)
    tap("补记这一天")
    tap("碎碎念")
    check(start==RecordStart(RecordKind.Thought,plans,person=friend.id))
    tap("返回")
    tap("上次见面 · 2 天前")
    await(note.text)
    tap("返回")
    tap("照片")
    await("还没有照片")
    tap("上次见面 · 2 天前")
    await("那天的我们")
    tap("返回")
    await("还没有照片")
    tap("吃喝")
    await("一起吃喝 · 1")
    tap("燕麦拿铁")
    check(opened=="food/tea")
    tap(visit.compactDate())
    await("那天的我们")
    tap("返回")
    await("一起吃喝 · 1")
}
