package com.localdiary.android

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.compose.runtime.Composable
import com.localdiary.android.data.Person
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyScanNamesakes(
    show:(@Composable ()->Unit)->Unit, tap:(String)->Unit, await:(String)->Node, shot:(String,String?)->Unit
) {
    val app=targetContext.applicationContext as DiaryApplication
    check(app.packageName.endsWith(".daycheck"))
    val line=ChatLine(false,"周末在门口见吧")
    val one=ScanSpeaker("小夏",null,listOf(0))
    val unknown=ChatScan(listOf(line),listOf(one))
    val two=ChatScan(listOf(ChatLine(false,"我先买票"),line),listOf(one,one.copy(indices=listOf(1))))
    val repeated=two.appendScreen(unknown)
    check(repeated.lines==two.lines+line && repeated.speakers.size==3) { "Ambiguous last line dropped" }
    val reverse=unknown.appendScreen(two.copy(lines=two.lines.reversed()))
    check(reverse.lines.size==3 && reverse.speakers.size==3) { "Ambiguous first line dropped" }
    val anonymous=unknown.copy(speakers=listOf(one.copy(nick=null)))
    check(anonymous.appendScreen(anonymous).lines.size==2)
    check(unknown.appendScreen(unknown).lines==listOf(line))
    fun flat(color:Int)=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888).apply{eraseColor(color)}
    val red=flat(Color.RED)
    val blue=flat(Color.BLUE)
    try {
        fun page(image:Bitmap)=unknown.copy(speakers=listOf(one.copy(avatar=image)))
        check(page(red).appendScreen(page(blue)).lines.size==2)
    } finally {red.recycle();blue.recycle()}

    val bitmap=groupSample(secondName="小夏")
    val scan=try {
        val rows=runBlocking{readChatScreen(bitmap,app.assets)}
        check(rows.map{it.nick}==listOf("小夏","小夏",null,"小夏","小夏","小夏"))
        val withoutFace=LocatedChat(line,Rect(0,0,20,20),"小夏")
        for (pair in listOf(rows.take(2),rows.take(2).reversed())) {
            val uncertain=groupSpeakers(bitmap,listOf(pair.first(),withoutFace,pair.last()))
            check(uncertain.speakers.map{it.indices}==listOf(listOf(0),listOf(1),listOf(2))) {
                "An early same-name match claimed a faceless message"
            }
            uncertain.speakers.forEach{it.avatar?.recycle()}
        }
        groupSpeakers(bitmap,rows)
    } finally {bitmap.recycle()}
    val people=listOf(Person("friend","小夏"))
    check(scan.speakers.size==2 && scan.suggestions(people).all{it==null})
    val confirmed=AtomicReference<List<ChatLine>>()
    val hints=AtomicReference<ChatHints>()
    try {
        show {ScreenshotReview(scan,{},stage={hints.set(it)},roster=people){confirmed.set(it)}}
        await("小夏（1）");await("小夏（2）")
        tap("查看 3 句")
        shot("scan-namesakes","小夏（临时 1）")
        tap("我想拍日落")
        await("只用称呼「小夏（1）」")
        tap("小夏（2）")
        await("小夏（临时 2）")
        tap("关联发言人 1");tap("小夏")
        await("小夏（临时）")
        shot("scan-override","小夏（临时）")
        tap("确认发言人并继续")
        val lines=checkNotNull(confirmed.get())
        check(lines.map{it.text}==scan.lines.map{it.text})
        val guest=checkNotNull(lines[1].author)
        check(guest.name=="小夏" && guest.id.startsWith("guest:"))
        check(lines.map{it.author?.id}==listOf("friend",guest.id,null,guest.id,guest.id,"friend"))
        check(hints.get().empty) { "A split group taught a nickname or an avatar" }
    } finally {
        show {}
        scan.speakers.forEach{it.avatar?.recycle()}
    }
}
