package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking

// Device check for AVDs with the Android HTML Viewer. Hand off only the
// synthetic sample, using a local file grant and an explicit system receiver.
internal fun Instrumentation.verifyOfflineHtmlViewer() {
    val ctx=targetContext
    check(ctx.packageName.endsWith(".daycheck"))
    check(android.provider.Settings.Global.getInt(ctx.contentResolver,"airplane_mode_on")==1)
    val sample=File(ctx.cacheDir,"share-sample.html")
    check(sample.readText().contains("年末的信"))
    val dir=File(ctx.cacheDir,"story-cards").apply {mkdirs()}
    val file=File.createTempFile("diary-",".html",dir)
    try {
        sample.copyTo(file,overwrite=true)
        val uri=androidx.core.content.FileProvider.getUriForFile(ctx,ctx.packageName+".cards",file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setClassName("com.android.htmlviewer","com.android.htmlviewer.HTMLViewerActivity")
            setDataAndType(uri,"text/html")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        // WebView virtual nodes aren't always indexed by findAccessibilityNodeInfosByText.
        fun hasBody(node:android.view.accessibility.AccessibilityNodeInfo?):Boolean {
            if(node==null)return false
            if(node.isVisibleToUser && node.text?.contains("等一封回信")==true)return true
            for(i in 0 until node.childCount)if(hasBody(node.getChild(i)))return true
            return false
        }
        val deadline=android.os.SystemClock.uptimeMillis()+15000L
        while (android.os.SystemClock.uptimeMillis()<deadline) {
            android.os.SystemClock.sleep(400)
            val window=uiAutomation.rootInActiveWindow ?: continue
            if(window.packageName.toString()!="com.android.htmlviewer")continue
            if(!hasBody(window))continue
            android.os.SystemClock.sleep(500)
            val shot=checkNotNull(uiAutomation.takeScreenshot())
            try{
                File(ctx.cacheDir,"system-html-preview.png").outputStream().use {
                    check(shot.compress(Bitmap.CompressFormat.PNG,100,it))
                }
            }finally{shot.recycle()}
            return
        }
        error("Android HTML Viewer did not display the sample")
    } finally {
        if(uiAutomation.rootInActiveWindow?.packageName.toString()=="com.android.htmlviewer")
            uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        file.delete()
    }
}

// Exercise the bytes exposed to a recipient, without launching another app.
@Suppress("DEPRECATION")
internal fun Instrumentation.verifyStoryExcerpt() = runBlocking {
    check(targetContext.packageName.endsWith(".daycheck"))
    val sample=File(targetContext.cacheDir,"share-sample.html")
    val root=File(targetContext.cacheDir,"story-cards/test-"+UUID.randomUUID()).apply{check(mkdirs())}
    val prefs=mutableSetOf<String>()
    val sandbox=object:ContextWrapper(targetContext) {
        override fun getFilesDir()=root
        override fun getCacheDir()=root
        override fun getSharedPreferences(name:String,mode:Int)=
            super.getSharedPreferences((root.name+name).also{prefs.add(it)},mode)
    }
    val app=Instrumentation.newApplication(DiaryApplication::class.java,sandbox) as DiaryApplication
    fun stream(file:StoryFile):ByteArray {
        val send=checkNotNull(app.sendStory(file).getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        check(send.type=="text/html" && !send.hasExtra(Intent.EXTRA_TEXT))
        val clip=checkNotNull(send.clipData)
        check(clip.itemCount==1)
        return checkNotNull(app.contentResolver.openInputStream(clip.getItemAt(0).uri)).use{it.readBytes()}
    }
    fun String.pick(vararg fragments:String)=storyExcerpt(fragments.map {
        val start=indexOf(it)
        check(start>=0)
        start until start+it.length
    })
    try {
        val line="“真的？”点了 3.5 元的茶。\r\n给你：https://example.org/cup?a=2。\n又来啦！又来啦！"
        val units=line.excerptUnits(true)
        check(units.map{line.substring(it)}==listOf("“真的？”","点了 3.5 元的茶。","给你：https://example.org/cup?a=2。","又来啦！","又来啦！"))
        check(units.last().first>units[3].last && line.excerptUnits(false).size==3)
        check(runCatching{"🍵".storyExcerpt(listOf(0..0))}.exceptionOrNull() is StaleStoryExcerpt)
        check(runCatching{line.storyExcerpt(emptyList())}.exceptionOrNull() is StaleStoryExcerpt)
        val stamp=checkNotNull(BitmapFactory.decodeResource(app.resources,R.drawable.drink_booth_mail))
        val image=Bitmap.createBitmap(720,448,Bitmap.Config.ARGB_8888)
        val bytes=try {
            image.eraseColor(0xffeff2f7.toInt())
            Canvas(image).drawBitmap(stamp,null,Rect(160,24,560,424),null)
            ByteArrayOutputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it));it.toByteArray()}
        } finally {stamp.recycle();image.recycle()}
        fun photo()=bytes.inputStream().use{app.photos.importOriginal(it)}
        val hiddenPhoto=photo()
        val visiblePhoto=photo()
        val day=LocalDate.of(2026,12,31)
        val then=day.toEpochDay()*86_400_000L
        val thought=Thought("secret-snapshot",then,"UTC","门牌号写在背面。邮筒旁边有只橘猫。",photos=listOf(photo()))
        val prefix="这句只留给自己。"
        val first="在海星街寄了今年最后一封信。"
        val second="希望它比我先到家。"
        val left=prefix+first+"取件码不公开。"
        val layout=DiaryPhotoLayout(listOf(left,second),listOf(hiddenPhoto))
            .insertMoment(1,0,"16:05",thought.text,emptyList(),UUID.randomUUID(),sourceId=thought.id)
            .writeConversation(0,left.length,left.length,UUID.randomUUID().toString(),
                listOf(ChatLine(false,"私人对话")),"朋友的备注")
        val entry=DiaryEntry("letter",day.toEpochDay(),then+1,"",layout.body,layout.offsets,
            photos=layout.photos,lettering=listOf(InkRun(prefix.length+5,prefix.length+first.length-1,Strong),
                InkRun(left.length,left.length+2,Marked)).encoded())
        val other=DiaryPhotoLayout(listOf("等一封回信。",""),listOf(visiblePhoto))
            .insertMoment(0,0,"16:05",thought.text,listOf(photo()),UUID.randomUUID(),sourceId=thought.id)
        val full=DiaryEntry("stamp",day.toEpochDay(),then+2,"",other.body,other.offsets,photos=other.photos)
        val rows=revisitRecords(listOf(entry,full),listOf(thought))
        val diary=rows.single{it.diary==entry}
        val note=rows.single{it.moment==thought}
        val text=diary.storyProse()
        check("私人对话" !in text && "门牌号" !in text && "取件码" in text)
        val excerpts=mapOf(diary.source.key to text.pick(first,second),
            note.source.key to note.storyProse().pick("邮筒旁边有只橘猫。"))
        val settings=StoryOptions(chats=true,quotes=true,photos=true,maskedWords="海星街",excerpts=excerpts)
        val partial=diary.selectedProse(text.pick("星街寄"),ShareTextMask("海星街"))
        check(partial.text=="＊＊寄")
        val forbidden=listOf("海星街","取件码","门牌号","私人对话","朋友的备注",prefix,thought.id,hiddenPhoto)
        val review=StoryRowReview(settings)
        rows.forEach { row->check(forbidden.none{it in review.body(row)}) }
        check("希望它" in review.body(diary) && "橘猫" in review.body(note))
        check(app.photos.storyPhotoChoices(rows,settings).map{it.ref}==listOf(visiblePhoto))
        val index=StoryChoiceIndex(rows,"letters")
        val form=index.initial().copy(excerpts=excerpts,words=settings.maskedWords)
        val store=StoryChoiceStore()
        val saved=store.save(index,form)
        check(store.restore(index,saved).excerpts==excerpts)
        val cold=StoryChoiceStore().restore(index,saved)
        check(cold.unavailable || cold.excerpts==excerpts)
        val page=app.storyHtml(listOf(diary),settings)
        try {
            val raw=stream(page).decodeToString()
            check(page.photos==0 && "data:image/jpeg" !in raw && forbidden.none{it in raw})
            check("在＊＊" in raw && "font-weight:bold;" in raw && "background:#ffebad;" in raw)
            check("回信" !in raw && "橘猫" !in raw)
            val altered=settings.copy(excerpts=mapOf(diary.source.key to text.pick(first)))
            check(!StorySource(listOf(diary),altered,null).matches(page,app.photos))
        } finally {page.discard()}
        val changed=entry.copy(markdown="不该带出的新内容。"+entry.markdown,
            photoOffsets=entry.photoOffsets.map{it+"不该带出的新内容。".length})
        val stale=runCatching{app.storyHtml(revisitRecords(listOf(changed),emptyList()),settings)}
        stale.getOrNull()?.discard()
        check(stale.exceptionOrNull() is StaleStoryExcerpt){"Stale offsets must never select text from a new revision"}
        val topic=app.storyHtml(rows,settings,"年末的信")
        try {
            val data=stream(topic)
            val html=data.decodeToString()
            check(topic.records==3 && topic.photos==1 && "data:image/jpeg;base64," in html)
            check(forbidden.none{it in html} && "等一封回信。" in html && "橘猫" in html && "先到家。" in html)
            check("<blockquote>" !in html && "<script" !in html && "https://" !in html && "http://" !in html)
            check(entry.markdown==layout.body && thought.text in entry.markdown)
            sample.writeBytes(data)
        } finally {topic.discard()}
    } finally {
        prefs.forEach{targetContext.deleteSharedPreferences(it)}
        root.deleteRecursively()
    }
}
