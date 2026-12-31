package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.*
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.Composable
import com.localdiary.android.data.*
import java.io.File
import java.time.*
import java.util.UUID
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyCreative(app:DiaryApplication,db:DiaryDatabase,day:LocalDate,files:MutableList<File>,
    show:(@Composable ()->Unit)->Unit,tap:(String)->Unit,shot:(String)->Unit,await:(String)->AccessibilityNodeInfo) {
    val refs=List(5){i->
        val ref=UUID.randomUUID().toString()
        val f=app.photos.original(ref)
        f.parentFile?.mkdirs();files+=f
        val bmp=Bitmap.createBitmap(900,if(i==4)1200 else 600,Bitmap.Config.ARGB_8888)
        bmp.eraseColor(listOf(0xffe3eeec,0xfff9ebdd,0xffedeaf6,0xffe7eef5,0xfff6eceb)[i].toInt())
        val c=Canvas(bmp)
        c.translate(120f,(bmp.height-580f)/2)
        MochiArtist().paint(c,660f,580f,listOf(Pose.OldPhoto,Pose.Pearls,Pose.Read,Pose.Rice,Pose.Nap)[i],1.2f)
        f.outputStream().use{bmp.compress(Bitmap.CompressFormat.JPEG,96,it)}
        bmp.recycle()
        ref
    }
    val intro="路过一家旧照相馆，橱窗里还贴着我们那年拍的合照。"
    val layout=DiaryPhotoLayout(listOf(intro,"老板说，照片一直留着，是因为那天我们笑得特别整齐。"),refs.take(1))
        .writeConversation(1,0,0,UUID.randomUUID().toString(),listOf(ChatLine(false,"还记得这张吗？"),ChatLine(true,"我居然还穿着那件衬衫！")),"私人姓名","私人场景")
        .insertMoment(1,0,"15:04","下次还要一起拍一张。",emptyList(),UUID.randomUUID(),sourceId="私人引用")
    val entry=DiaryEntry("letter",day.toEpochDay(),0,"",layout.body,layout.offsets,placeName="私人地点",photos=layout.photos)
    val entries=listOf(entry,entry.copy(id="last",epochDay=day.plusMonths(6).toEpochDay(),markdown="把照片贴进了新相册，旁边还空着一页。",photoOffsets=listOf(0),photos=listOf(refs[2])))
    val meals=listOf(Thought("tea",day.plusDays(3).atTime(16,10).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),ZoneId.systemDefault().id,"我们一人喝了一半。",true,FoodDetails(FoodKind.Drink,"巷口茶铺","桂花乌龙",nextOrder="私人备注"),photos=listOf(refs[1])),
        Thought("rice",day.plusDays(7).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),ZoneId.systemDefault().id,"等红灯的时候，闻到了隔壁饭馆的米饭香。",photos=listOf(refs[3])))
    val rows=revisitRecords(entries,meals).reversed()
    val topic=Keepsake("topic","topic","旧照片里的夏天",recordKeys=rows.map{it.source.key},topicIcon="friends")
    val note="那天拍了四次，只有这一张，谁也没眨眼。"
    val coffee=UUID.randomUUID().toString()
    val sample=app.photos.original(coffee)
    files+=sample
    context.assets.open("sample-coffee.png").use{input->sample.outputStream().use{input.copyTo(it)}}
    val opening="进来躲雨的时候，店里只剩靠窗的一张小桌。"
    val coffeeLayout=DiaryPhotoLayout(listOf(opening,"雨停了，杯底还剩一小口。我们又坐了半个小时。"),listOf(coffee))
        .writeConversation(1,0,0,UUID.randomUUID().toString(),listOf(ChatLine(false,"雨好像停了。"),ChatLine(true,"假装没看见吧。")),"不公开","也不公开")
    val cafe=entry.copy(id="coffee",markdown=coffeeLayout.body,photos=coffeeLayout.photos,photoOffsets=coffeeLayout.offsets)
    val coffeeRow=revisitRecords(listOf(cafe),emptyList()).single()
    runBlocking {
        db.diaries().save(entry)
        db.writePostcard(refs.first(),checkNotNull(db.postcard(app.photos,refs.first())),note)
        val safe=app.storyHtml(rows,StoryOptions(dates=false,quotes=false,omitted=setOf(refs[2])),"")
        try{
            val html=safe.file.readText()
            check(safe.records==4 && safe.photos==3)
            check(listOf("私人","2027.","还记得这张","下次还要","<script","file://","content://",note,topic.title).none{it in html})
            check(refs.none{it in html})
            val intent=app.sendStory(safe).getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            check(intent.type=="text/html" && (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0)
            val uri=checkNotNull(intent.clipData).getItemAt(0).uri
            check(app.contentResolver.openInputStream(uri)!!.bufferedReader().use{it.readText()}==html)
        }finally{safe.discard()}
        check(!safe.file.exists())
        val hidden=app.storyHtml(rows,StoryOptions(chats=true,maskedWords="夏天，旧照相馆、桂花,还记得,一起拍一张"),topic.title)
        try{
            val html=hidden.file.readText()
            check(listOf("夏天","旧照相馆","桂花","还记得","一起拍一张").none{it in html})
            check("＊＊" in html && "旧照相馆" in entry.markdown)
        }finally{hidden.discard()}
        val address="深圳市南山区科苑路"
        val overlap=entry.copy(markdown="在${address}拍照，哈哈哈！AbaBA & <晴>",photos=emptyList(),photoOffsets=emptyList())
        val redacted=app.storyHtml(revisitRecords(listOf(overlap),emptyList()),
            StoryOptions(maskedWords="深圳市南山区、南山区科苑路,哈哈，aba\n深圳"),"周末 · "+address)
        try{
            val raw=redacted.file.readText()
            check("<title>周末 · ＊＊</title>" in raw)
            check("在＊＊拍照，＊＊！＊＊ &amp; &lt;晴&gt;" in raw)
            check(listOf("深圳","科苑路","哈").none{it in raw} && address in overlap.markdown)
        }finally{redacted.discard()}
        val escaped=app.storyHtml(revisitRecords(listOf(entry.copy(markdown="<script>alert('x')</script> & text",photos=emptyList(),photoOffsets=emptyList())),emptyList()),StoryOptions(),"<img src=x>")
        try{
            val raw=escaped.file.readText()
            check("&lt;script&gt;" in raw && "<script>" !in raw && "&lt;img src=x&gt;" in raw)
        }finally{escaped.discard()}
        val topicPage=app.storyHtml(rows,StoryOptions(chats=true),topic.title)
        try{
            val html=topicPage.file.readText()
            check("下次还要" in html && "还记得这张" in html && "私人" !in html)
            check(html.indexOf(intro)<html.indexOf("<figure>") && html.indexOf("<figure>")<html.indexOf("老板说"))
            topicPage.file.copyTo(File(app.cacheDir,"ease-story.html"),overwrite=true)
        } finally{topicPage.discard()}
        check(runCatching{app.storyHtml(emptyList(),StoryOptions())}.exceptionOrNull() is EmptyStory)
        val coffeePage=app.storyHtml(listOf(coffeeRow),StoryOptions(chats=true))
        try{
            val raw=coffeePage.file.readText()
            check(coffeePage.photos==1 && raw.contains("假装没看见") && !raw.contains("不公开"))
            check(raw.indexOf(opening)<raw.indexOf("<figure>") && raw.indexOf("<figure>")<raw.indexOf("<section>"))
            coffeePage.file.copyTo(File(app.cacheDir,"ease-coffee.html"),overwrite=true)
        }finally{coffeePage.discard()}
        val light=app.storyHtml(listOf(coffeeRow),StoryOptions(compact=true,photos=false))
        try{
            val raw=light.file.readText()
            check(light.photos==0 && "data:image/jpeg" !in raw && "假装没看见" !in raw && opening in raw)
        }finally{light.discard()}
        val source=checkNotNull(app.photos.decode(refs[4],1024))
        val long=PostcardLayout(app,"冬天的第一封信。\n".repeat(50)+"写完了。")
        check(long.count>4)
        for(i in 0 until long.count)long.render(app,source,LetterStamp.Bloom,null,i).recycle()
        source.recycle()
    }
    check(stripSpan(rows.map{it.source.date})=="2027.08 – 2028.02")
    show {ShareCardAction(coffeeRow,null,emptyList())}
    tap("分享记录");tap("分享网页");tap("附上对话")
    shot("share")
    tap("预览");await("网页正文");await(opening);SystemClock.sleep(400);shot("article")
    fun topicScreen(){show {TopicDetail(topic,rows,false,{_,_->},{},{},{})}}
    topicScreen()
    tap("专题选项");tap("分享网页");tap("用专题名")
    shot("choose")
    tap("预览");await("网页正文");await(topic.title);SystemClock.sleep(400);shot("story")
    tap("返回");tap("返回")
    tap("专题选项");tap("专题拍贴");await("拍贴预览");shot("strip-topic")
    show {DayPhotos(day,calendarRecords(entries,meals.takeLast(1),meals.take(1)),app.photos,{},{},true)}
    await("查看照片背面留言");shot("backs");tap("查看照片背面留言")
    tap("做明信片");await("明信片预览");shot("post")
    tap("花开");await("明信片预览");shot("green")
    show {PostcardStudio(app.photos,refs[4],"冬天的第一封信。\n".repeat(20),day){}}
    await("明信片预览");tap("下一张");await("明信片预览");shot("long")
    val memory=SearchMemory(app)
    val fav=RecentSearch("小夏",RecordKind.Diary,SearchFilters(required=setOf(AttachmentFilter.Photo)))
    val recent=RecentSearch("柠檬茶",RecordKind.Food,SearchFilters())
    memory.replace(listOf(fav,recent))
    show{RecordSearch(entries,meals.takeLast(1),meals.take(1),null,{},{_,_,_->})}
    tap("最近搜索");tap("固定搜索");await("已固定");shot("pinned");tap("清空最近")
    check(memory.read()==listOf(fav.copy(pinned=true)))
    tap("小夏");await("清除")
    repeat(9){memory.save(memory.read(),recent.copy(query="茶$it"))}
    check(memory.read().size==7 && memory.read().first().pinned)
    check(memory.save(memory.read(),fav).count{it.query=="小夏"}==1)
}
