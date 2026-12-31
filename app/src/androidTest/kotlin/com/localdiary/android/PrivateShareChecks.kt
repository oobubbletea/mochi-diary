package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.util.Base64
import androidx.compose.ui.geometry.Rect
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.RecordComment
import com.localdiary.android.data.Thought
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking

// Read the stream that a recipient would get, without launching the chooser.
@Suppress("DEPRECATION")
internal fun Instrumentation.verifyPrivateShare() = runBlocking {
    val dir=File(targetContext.cacheDir,"story-cards/test-"+UUID.randomUUID()).apply{check(mkdirs())}
    val prefs=mutableSetOf<String>()
    val context=object:ContextWrapper(targetContext){
        override fun getFilesDir()=dir
        override fun getCacheDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=
            super.getSharedPreferences((dir.name+name).also{prefs.add(it)},mode)
    }
    val app=Instrumentation.newApplication(DiaryApplication::class.java,context) as DiaryApplication
    fun stream(chooser:Intent,type:String):ByteArray {
        val send=checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        check(send.type==type && !send.hasExtra(Intent.EXTRA_TEXT))
        val clip=checkNotNull(send.clipData)
        check(clip.itemCount==1)
        return checkNotNull(app.contentResolver.openInputStream(clip.getItemAt(0).uri)).use{it.readBytes()}
    }
    try {
        val jpeg=File(dir,"source.jpg")
        val bitmap=Bitmap.createBitmap(120,80,Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(0xffa22719.toInt())
            jpeg.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.JPEG,95,it))}
        } finally {bitmap.recycle()}
        ExifInterface(jpeg.path).apply{
            setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION,"private-camera-notes")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF,"N")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE,"24/1,8/1,0/1")
            saveAttributes()
        }
        check(ExifInterface(jpeg.path).getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)!=null)
        val photo=jpeg.inputStream().use{app.photos.importOriginal(it)}
        for (food in listOf(true,false)) {
            fun quoted(text:String):RevisitRecord {
                val snapshot=DiaryPhotoLayout(listOf("18:00 出发"),emptyList())
                    .insertMoment(0,0,"次日 01:23",text,listOf(photo),UUID.randomUUID(),food=food)
                val diary=DiaryEntry("pic-only",20000,0,"",snapshot.body,snapshot.offsets,photos=snapshot.photos)
                return revisitRecords(listOf(diary),emptyList()).single()
            }
            val imageOnly=quoted("")
            check("次日 01:23" in imageOnly.excerpt && imageOnly.cardExcerpt()=="18:00 出发")
            val typed=quoted("19:45 到海边")
            check("19:45 到海边" in typed.cardExcerpt() && "01:23" !in typed.cardExcerpt())
        }
        val source=Thought("private-source",1000,"UTC","旧记录私语",placeName="定位字段")
        val member=ChatMember("private-contact","备注姓名")
        val id=UUID.randomUUID().toString()
        val layout=DiaryPhotoLayout(listOf("散步到深圳市","南山区科苑路，<晚安>"),listOf(photo))
            .writeConversation(1,3,3,id,listOf(ChatLine(false,"秘密消息送到东街",member)),"聊天称呼","私人场景")
            .insertMoment(0,4,"17:37",source.text,emptyList(),UUID.randomUUID(),sourceId=source.id)
        val entry=DiaryEntry("main",20000,0,"",layout.body,layout.offsets,photos=layout.photos,
            placeName="未公开位置",comments=listOf(RecordComment("hidden","2024-10-04T12:30Z","私人评论")),
            lettering=listOf(InkRun(0,6,Strong),InkRun(8,11,Marked)).encoded())
        val options=StoryOptions(dates=false,photos=false,quotes=false,
            maskedWords="深圳市南山区、南山区科苑路,东街",excluded=setOf("thought/"+source.id))
        val forbidden=listOf("深圳","南山区","科苑路",member.id,member.name,id,"聊天称呼","私人场景","旧记录私语",
            "定位字段","未公开位置","私人评论",source.id,"17:37","2024.10.04",photo,"东街")
        suspend fun html(entries:List<DiaryEntry>,settings:StoryOptions,topic:Boolean=false):String {
            val rows=revisitRecords(entries,if(topic)listOf(source) else emptyList())
            val story=app.storyHtml(rows,settings,if(topic)"深圳市南山区的散步" else null)
            try {
                val raw=stream(app.sendStory(story),"text/html").decodeToString()
                check(forbidden.none{it in raw}){"Private field leaked: "+forbidden.first{it in raw}}
                return raw
            } finally {story.discard()}
        }
        val single=html(listOf(entry),options)
        val row=revisitRecords(listOf(entry),emptyList()).single()
        val summary=StoryRowReview(options).body(row)
        check(forbidden.none{it in summary} && "秘密消息" !in summary && "散步到＊＊" in summary)
        val withChat=StoryRowReview(options.copy(chats=true,quotes=true)).body(row)
        check(forbidden.none{it in withChat} && "秘密消息送到＊＊" in withChat)
        check("旧记录私语" in StoryRowReview(options.copy(quotes=true,excluded=emptySet())).body(row))
        check("匿名＊＊"==StoryRowReview(options).body(revisitRecords(emptyList(),listOf(source.copy(text="匿名东街"))).single()))
        check("<span style='font-weight:bold;'>散步到</span>＊＊" in single && "，&lt;晚安&gt;" in single)
        check("秘密消息" !in single && "data:image/jpeg" !in single)
        val topic=html(listOf(entry),options.copy(chats=true,quotes=true,photos=true),true)
        check("<title>＊＊的散步</title>" in topic && "秘密消息送到＊＊" in topic)
        val data=Regex("""data:image/jpeg;base64,([^']+)""").findAll(topic).single().groupValues[1]
        val exif=ExifInterface(Base64.decode(data,Base64.DEFAULT).inputStream())
        check(exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)==null)
        check(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)==null)
        val noPhoto=html(listOf(entry),options.copy(photos=true,omitted=setOf(photo)))
        check("data:image/jpeg" !in noPhoto)
        app.checkStorySelection(jpeg){stream(app.sendStory(it),"text/html").decodeToString()}

        // No live contact is needed to mask old roster snapshots. Copied names
        // and OCR addresses can contain line breaks or invisible separators.
        val spaced=DiaryPhotoLayout(listOf("后来去南 \n山区找小\u200b鹿，一起喝茶"),emptyList())
            .writeConversation(0,0,0,id,listOf(ChatLine(false,"小\n鹿说在南\u200b山 区见！",member)),"聊天称呼","私人场景")
            .writeConversation(0,0,0,UUID.randomUUID().toString(),
                listOf(ChatLine(false,"已经到北门",member.copy(name="改名后的备注"))))
            .insertMoment(0,0,"17:37","在南　山区和小\n鹿碰面",emptyList(),UUID.randomUUID(),sourceId="walk")
        val page=entry.copy(markdown=spaced.body,photos=emptyList(),photoOffsets=emptyList(),lettering="")
        val masked=html(listOf(page),options.copy(quotes=true,chats=true,maskedWords="小鹿、南山区"))
        check("后来去＊＊找＊＊，一起喝茶" in masked && "＊＊说在＊＊见！" in masked && "在＊＊和＊＊碰面" in masked)
        check("已经到北门" in masked && "改名后的备注" !in masked)
        check('鹿' !in masked && '南' !in masked && "\u200b" !in masked && "小\u200b鹿" in page.markdown)

        // Detect one secret across several consecutive messages, before
        // anonymisation. Different members may have the same display name.
        val other=member.copy(id="another-private-contact")
        val split=DiaryPhotoLayout(listOf("公开散步"),emptyList()).writeConversation(0,0,0,id,listOf(
            ChatLine(false,"号码是138123",member), ChatLine(false,"45\u200b6",member),
            ChatLine(false,"78<见面>&",member), ChatLine(false,"周",member), ChatLine(false,"末",other),
            ChatLine(true,"单位在南"), ChatLine(true,"山区"), ChatLine(true,"小"),
            ChatLine(false,"鹿"), ChatLine(false,"去花"), ChatLine(false,"园路买书")
        ),"聊天称呼","私人场景")
        val splitPage=page.copy(markdown=split.body)
        val splitOptions=options.copy(chats=true,maskedWords="13812345678、周末、南山区、小鹿、花园路")
        val splitHtml=html(listOf(splitPage),splitOptions)
        val bubbles=splitHtml.substringAfter("<section>").substringBefore("</section>")
        check(bubbles=="<p>朋友1　号码是＊＊</p><p>朋友1　＊＊</p><p>朋友1　＊＊&lt;见面&gt;&amp;</p>"+
            "<p>朋友1　周</p><p>朋友2　末</p><p class='me'>单位在＊＊</p><p class='me'>＊＊</p>"+
            "<p class='me'>小</p><p>鹿</p><p>去＊＊</p><p>＊＊买书</p>")
        check(other.id !in splitHtml && "138123" in splitPage.markdown)
        check("<section>" !in html(listOf(splitPage),splitOptions.copy(chats=false)))

        // A copied number and an OCR contact can use different keyboards than
        // the mask field. Match both directions without normalizing public text.
        val clerk=ChatMember("guest:baker","面包店员")
        val mixed=DiaryPhotoLayout(listOf("取货码ＡＢ","－０９，别忘了Ｑ版卡片！"),listOf(photo))
            .writeConversation(0,0,0,id,listOf(
                ChatLine(false,"电话１３８　12",clerk),ChatLine(false,"３４\u200b５６７８，下午见！",clerk),
                ChatLine(true,"请发给Mei_07"),ChatLine(false,"收到！",member)
            ),"聊天称呼","私人场景")
            .insertMoment(0,0,"17:37","联系 mei_07，记得带伞。",emptyList(),UUID.randomUUID(),sourceId="market")
        val mixedPage=page.copy(markdown=mixed.body,photoOffsets=mixed.offsets,photos=mixed.photos)
        val mixedHtml=html(listOf(mixedPage),options.copy(chats=true,quotes=true,
            maskedWords="13812345678，ＭＥＩ＿０７、ab-09"))
        check("取货码＊＊</p><p>，别忘了Ｑ版卡片！" in mixedHtml)
        check("朋友1　电话＊＊</p><p>朋友1　＊＊，下午见！" in mixedHtml)
        check("请发给＊＊" in mixedHtml && "联系 ＊＊，记得带伞。" in mixedHtml)
        check(listOf("１３８","５６７８","ＡＢ","０９","mei_07",clerk.name,clerk.id).none{mixedHtml.contains(it,true)})
        check("电话１３８　12" in mixedPage.markdown && "Mei_07" in mixedPage.markdown)
        val maskedDate=html(listOf(mixedPage),options.copy(dates=true,maskedWords="２０２４．１０．０４"))
        check("<time>＊＊" in maskedDate)

        // A phone copied from a contact and the same number from OCR can
        // use different separators. Check both recipients and the source.
        val number="13812345678"
        val messages=listOf(ChatLine(false,"联系１３８－１２",clerk),ChatLine(false,"３４‑５６７８，见！",clerk))
        val note="小\uFE0F舟的号码 138-1234-5678，标记❤\uFE0F，保留☀\uFE0F"
        val hiddenNote="＊＊的号码 ＊＊，标记＊＊，保留☀\uFE0F"
        val phoneLayout=DiaryPhotoLayout(listOf(note),emptyList()).writeConversation(0,0,0,id,messages)
        val phoneEntry=page.copy(markdown=phoneLayout.body)
        val words="$number、小舟、❤"
        val phoneHtml=html(listOf(phoneEntry),options.copy(chats=true,maskedWords=words))
        check(hiddenNote in phoneHtml && "<p>联系＊＊</p><p>＊＊，见！</p>" in phoneHtml)
        val phoneCard=CardContent(note,emptyList(),null,"电话 １３８ １２３４—５６７８",emptyList(),false,messages,null)
        val pageCard=app.cardPages(phoneCard,words).single()
        check(pageCard.text==hiddenNote && pageCard.place=="电话 ＊＊")
        check(pageCard.chat==listOf(ChatLine(false,"联系＊＊"),ChatLine(false,"＊＊，见！")))
        check(note in phoneEntry.markdown && "－１２" in phoneCard.chat.first().text)
        val grouped=ShareTextMask("１３８－１２３４－５６７８")
        check(grouped.mask("拨 $number，或 138–1234-5678")=="拨 ＊＊，或 ＊＊")
        check(grouped.mask("13 13812345678")=="13 ＊＊")
        val separate=listOf(messages.first(),messages.last().copy(author=member))
        check(grouped.maskChat(separate)==separate)
        check(grouped.maskParagraphs(listOf("电话１３８-", "１２３４ ５６７８。")).map{it.text}==listOf("电话＊＊","。"))
        val styledText="\n去花园路口等小舟，一起去看海<3\n"
        val end=styledText.indexOf('等')
        val meet=styledText.indexOf('小')
        val styled=page.copy(markdown=styledText,lettering=listOf(
            InkRun(0,end+1,Strong),InkRun(meet,meet+1,Slanted),InkRun(meet+1,styledText.length,Marked)
        ).encoded())
        val rich=html(listOf(styled),options.copy(maskedWords="花园路口、小舟"))
        check("<p><span style='font-weight:bold;'>去</span>＊＊<span style='font-weight:bold;'>等</span>＊＊"+
            "<span style='background:#ffebad;'>，一起去看海&lt;3</span></p>" in rich)
        check("花园路口" !in rich && "小舟" !in rich && "font-style:italic;" !in rich.substringAfter("<article>"))
        check(styled.markdown==styledText)
        val unrelated="AB-09，2026-12-31，138-1234，138号桌1234-5678，138-1234-5679，13812-345678"
        check(ShareTextMask("AB09、20261231、1381234、$number").mask(unrelated)==unrelated)
        check(ShareTextMask("小\uFE00舟、❤\uFE0F").mask("小舟❤")=="＊＊＊＊")

        // The parser rejects a missing roster entry. Raw Markdown must not become prose.
        val damaged=DiaryPhotoLayout(listOf("公开的开头和结尾"),emptyList())
            .writeConversation(0,5,5,id,listOf(ChatLine(false,"秘密消息",member)),"聊天称呼","私人场景")
            .body.replace("> @0：","> @9：")
        val broken=DiaryEntry("bad",20000,0,"",damaged)
        for(allow in listOf(false,true)){
            val safe=html(listOf(broken),options.copy(chats=allow))
            check("公开的开头" in safe && "和结尾" in safe && "秘密消息" !in safe && "diary-chat" !in safe)
        }
        val incomplete=damaged.substringBefore("<!-- /diary-chat")
        check(incomplete.shareableProse()==null)
        // The two photo cuts land inside different markers. Neither adjacent
        // paragraph contains the complete opening or closing tag on its own.
        val cuts=listOf(split.body.indexOf("<!-- diary-chat")+2,split.body.indexOf("<!-- /diary-chat")+2)
        check(cuts[0]>1 && cuts[1]>cuts[0])
        val cut=splitPage.copy(id="cut",photos=listOf(photo,photo),photoOffsets=cuts)
        val fallback=DiaryEntry("fallback",20000,0,"","保留这篇")
        val cutRows=revisitRecords(listOf(cut),emptyList())
        check(app.photos.storyPhotoChoices(cutRows,options.copy(photos=true)).isEmpty())
        for(allow in listOf(false,true)){
            val result=html(listOf(cut,fallback),options.copy(photos=allow,chats=allow),true)
            check("保留这篇" in result && "号码是" !in result && "公开散步" !in result &&
                "diary-chat" !in result && "data:image/jpeg" !in result)
        }
        val partial=entry.copy(id="partial",markdown=incomplete,photoOffsets=listOf(0))
        val safe=html(listOf(broken,partial),options.copy(photos=true),true)
        check("data:image/jpeg" !in safe && "秘密消息" !in safe)
        check(entry.markdown==layout.body && source.text in entry.markdown && member.id in entry.markdown)

        val card=CardContent("",listOf(photo),null,null,emptyList(),false,emptyList(),null)
        val area=Rect(500f,150f,650f,320f)
        val png=stream(app.sharePages(listOf(card),listOf(listOf(area))),"image/png")
        val flat=checkNotNull(BitmapFactory.decodeByteArray(png,0,png.size))
        try {
            check(flat.getPixel(550,240)==0xff41454c.toInt())
            check(android.graphics.Color.red(flat.getPixel(450,240))>140)
            check("private-camera-notes" !in png.decodeToString())
        } finally {flat.recycle()}
    } finally {
        prefs.forEach{targetContext.deleteSharedPreferences(it)}
        dir.deleteRecursively()
    }
}

private suspend fun DiaryApplication.checkStorySelection(jpeg:File,read:(StoryFile)->String) {
    fun copy()=jpeg.inputStream().use{photos.importOriginal(it)}
    val a=copy()
    val b=copy()
    val other=copy()
    fun snapshot(id:String,source:String,photo:String):DiaryEntry {
        val block=DiaryPhotoLayout(listOf("散步"),emptyList()).insertMoment(0,0,"18:07",
            "引用"+source,listOf(photo),UUID.randomUUID(),sourceId=source)
        return DiaryEntry(id,20000,0,"",block.body,block.offsets,photos=block.photos)
    }
    suspend fun preview(rows:List<RevisitRecord>,options:StoryOptions,count:Int,missing:Int=0):String {
        val file=storyHtml(rows,options)
        try {
            val text=read(file)
            check(file.photos==count && file.missing==missing)
            check(Regex("data:image/jpeg;base64,").findAll(text).count()==count)
            return text
        } finally {file.discard()}
    }
    // Two different diaries quote one missing source. Identical bytes from a
    // different source must stay independent, even when rows change order.
    val rows=revisitRecords(listOf(snapshot("a","coffee",a),snapshot("b","coffee",b),
        snapshot("c","tea",other)),emptyList())
    val all=StoryOptions()
    val choices=photos.storyPhotoChoices(rows,all)
    val group=choices.single{a in it.copies}
    check(group.copies==setOf(a,b) && choices.single{it.ref==other}.copies==setOf(other))
    val omitted=group.updateOmissions(emptyList(),selected=false)
    val hidden=StoryPhotoSelection(choices,omitted)
    preview(rows,hidden.forPreview(all),1)
    val onlyB=StoryOptions(excluded=setOf("diary/a","diary/c"))
    val narrowed=photos.storyPhotoChoices(rows.reversed(),onlyB)
    check(narrowed.single().ref==b && narrowed.single().copies==setOf(a,b))
    val onePreviouslyHidden=StoryPhotoSelection(narrowed,listOf(a))
    preview(rows,onePreviouslyHidden.forPreview(onlyB),0)
    preview(rows,onlyB.copy(omitted=setOf(a)),0)
    val selected=narrowed.single().updateOmissions(omitted,selected=true)
    preview(rows,StoryPhotoSelection(narrowed,selected).forPreview(onlyB),1)
    preview(rows,StoryPhotoSelection(choices,selected).forPreview(all),3)
    preview(rows,all.copy(quotes=false),0)

    // An excluded source is removed from the topic before the user returns
    // to the filter and taps deselect/select all. Its quotes must stay out.
    val keys=rows.map{it.source.key}
    val picked=mapOf("thought/coffee" to false).setStoryRows(keys,false).setStoryRows(keys,true)
    val filtered=preview(rows,StoryOptions(excluded=picked.storyExclusions(rows)),1)
    check("引用coffee" !in filtered && "引用tea" in filtered)
    val added=rows+revisitRecords(listOf(DiaryEntry("extra",20000,0,"","新增私语")),emptyList())
    check("新增私语" !in preview(added,StoryOptions(excluded=picked.storyExclusions(added)),1))
    val more=picked.setStoryRows(listOf("diary/extra"),true)
    check("新增私语" in preview(added,StoryOptions(excluded=more.storyExclusions(added)),1))

    val bad=snapshot("broken","private",a).copy(photoOffsets=listOf(-1))
    val damaged=revisitRecords(listOf(bad,snapshot("intact","tea",other)),emptyList())
    check(photos.storyPhotoChoices(damaged,all).single().ref==other)
    check("引用private" !in preview(damaged,all,1))

    // A top-of-entry image is unavailable during review, then reappears.
    val late=UUID.randomUUID().toString()
    val page=DiaryEntry("late",20000,0,"","等雨停",listOf(0),photos=listOf(late))
    val single=revisitRecords(listOf(page),emptyList())
    val first=StoryPhotoSelection(photos.storyPhotoChoices(single,all),emptyList())
    check(first.choices.isEmpty())
    jpeg.copyTo(photos.original(late))
    check("等雨停" in preview(single,first.forPreview(all),0,missing=1))
    val refreshed=photos.storyPhotoChoices(single,all)
    val off=refreshed.single().updateOmissions(emptyList(),selected=false)
    preview(single,StoryPhotoSelection(refreshed,off).forPreview(all),0)
    val on=refreshed.single().updateOmissions(off,selected=true)
    preview(single,StoryPhotoSelection(refreshed,on).forPreview(all),1)
}
