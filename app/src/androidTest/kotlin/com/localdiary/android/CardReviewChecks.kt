package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Parcel
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking

private fun Bundle.cardParcel():Bundle {
    val parcel=Parcel.obtain()
    try {
        parcel.writeBundle(this)
        check(parcel.dataSize()<2048)
        parcel.setDataPosition(0)
        return checkNotNull(parcel.readBundle())
    } finally {parcel.recycle()}
}

@Suppress("DEPRECATION")
internal fun Instrumentation.verifyCardReview()=runBlocking {
    val original="原文不公开".repeat(100000)
    val state=LongTextState(original)
    val store=LongTextStore()
    val key="share-card/diary/example"
    val initial=store.save(key,state).cardParcel()
    check(LongTextStore().restore(key,initial,original).cardField().text==original)
    val edited=TextFieldValue("公开片段".repeat(10000),TextRange(4,0))
    state.field=edited
    val saved=store.save(key,state).cardParcel()
    check(store.restore(key,saved,original).cardField()==edited)
    val lost=LongTextStore().restore(key,saved,original)
    check(lost.unavailable && lost.cardField().text.isEmpty())
    check(edited.cardSelection()=="公开片段")
    check("".addShareWord("，小\n舟，")=="小 舟")
    check("ＡＢ-09、小 舟".addShareWord("ab-09")=="ＡＢ-09、小 舟")
    check("小舟".addShareWord("去河边，看日落")==null)
    check("小舟".addShareWord("桥上")=="小舟、桥上")
    val id=UUID.randomUUID().toString()
    fun chat(text:String,partner:String):MatchResult {
        val body=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,id,
            listOf(ChatLine(false,text,ChatMember("private","私人备注"))),partner,"私人场景").body
        return checkNotNull(conversationPattern.matchEntire(body))
    }
    val first=chat("下次见","小舟")
    val version=versionOf(first.value)
    check(listOf(first).reviewedCardChat(id,version)===first)
    check(listOf(chat("改后的私语","小舟")).reviewedCardChat(id,version)==null)
    check(listOf(chat("下次见","新称呼")).reviewedCardChat(id,version)==null)
    check(listOf(first,first).reviewedCardChat(id,version)==null)

    val root=File(targetContext.cacheDir,"story-cards/review-"+UUID.randomUUID()).apply{check(mkdirs())}
    val prefs=mutableSetOf<String>()
    val isolated=object:ContextWrapper(targetContext){
        override fun getFilesDir()=root
        override fun getCacheDir()=root
        override fun getSharedPreferences(name:String,mode:Int)=
            super.getSharedPreferences((root.name+name).also{prefs.add(it)},mode)
    }
    val app=Instrumentation.newApplication(DiaryApplication::class.java,isolated) as DiaryApplication
    fun solid(color:Int):ByteArray {
        val image=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888)
        val bytes=ByteArrayOutputStream()
        try {
            image.eraseColor(color)
            check(image.compress(Bitmap.CompressFormat.PNG,100,bytes))
            return bytes.toByteArray()
        } finally {image.recycle()}
    }
    suspend fun capture(card:CardContent,name:String){
        val image=app.cardBitmap(card)
        try {
            check(image.width==1080 && image.height==1920)
            File(targetContext.cacheDir,name).outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
        } finally {image.recycle()}
    }
    try {
        val ref=app.photos.importOriginal(solid(0xffc03929.toInt()).inputStream())
        val base=CardContent("",listOf(ref),null,null,emptyList(),false,emptyList(),null)
        val clerk=ChatMember("guest:baker","小舟")
        val friend=ChatMember("friend","小舟")
        val sample=base.copy(text="小舟和小 舟在桥边，带着Ｑ版贴纸。",photos=emptyList(),
            date="12月31日",place="桥边的小店",partner="小舟等2人",
            chat=listOf(ChatLine(false,"取货码ＡＢ",clerk),ChatLine(false,"－０９，给小舟",clerk),
                ChatLine(false,"小",clerk),ChatLine(false,"舟",friend),ChatLine(true,"小\n舟，出发！")))
        val safe=app.cardPages(sample,"小舟、桥边, ab-09，12月").single()
        check(safe.text=="＊＊和＊＊在＊＊，带着Ｑ版贴纸。" && safe.partner=="＊＊等2人")
        check(safe.date=="＊＊31日" && safe.place=="＊＊的小店")
        check(safe.chat==listOf(ChatLine(false,"朋友1　取货码＊＊"),ChatLine(false,"朋友1　＊＊，给＊＊"),
            ChatLine(false,"朋友1　小"),ChatLine(false,"朋友2　舟"),ChatLine(true,"＊＊，出发！")))
        val unmasked=app.cardPages(sample).single()
        check(unmasked.text==sample.text && unmasked.chat==sample.chat.anonymousChat())
        check(!listOf(safe).sameMaskLayout(listOf(unmasked)) && sample.chat.first().author==clerk)
        // Compare the actual recipient PNG with the protected preview without
        // invoking any external app. No text should travel alongside it.
        val chooserWords=app.sharePages(listOf(safe),listOf(emptyList()))
        val wordsIntent=checkNotNull(chooserWords.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        check(!wordsIntent.hasExtra(Intent.EXTRA_TEXT))
        val wordsUri=checkNotNull(wordsIntent.clipData).getItemAt(0).uri
        val actual=checkNotNull(app.contentResolver.openInputStream(wordsUri)).use{checkNotNull(BitmapFactory.decodeStream(it))}
        try {
            val expected=app.cardBitmap(safe)
            try { check(actual.sameAs(expected)) } finally { expected.recycle() }
        } finally { actual.recycle() }
        val text=(1..34).joinToString("\n"){"第${it}天，我们从河边走回了家。"}
        val lines=(1..18).map{ChatLine(it%2==0,"第${it}次来，还是坐在窗边吧。")}
        val long=base.copy(text=text,chat=lines,date="2026 年 12 月 29 日",mascot=true,portrait=true,
            place="河畔书店 · 老街尽头的转角咖啡馆 · 二楼临窗的阅读区",
            partner="在海边一起拍了很多照片、约好周末去爬山的小伙伴们")
        val pages=app.cardPages(long)
        val sanitized=app.cardPages(long,"河边、窗边、咖啡馆")
        check(sanitized.size>1 && sanitized.joinToString(""){it.text}==text.replace("河边","＊＊"))
        check(sanitized.flatMap{it.chat}.joinToString(""){it.text}==lines.joinToString(""){it.text.replace("窗边","＊＊")})
        check(sanitized.none{it.place?.contains("咖啡馆")==true})
        check(pages.size>3 && pages.joinToString(""){it.text}==text)
        check(pages.flatMap{it.photos}==listOf(ref) && pages.flatMap{it.chat}==lines)
        check(pages.drop(1).all{it.date==null && it.place==null})
        check(pages.all{(it.partner!=null)==it.chat.isNotEmpty()})
        capture(pages.first(),"card-review-long.png")
        capture(pages.first{it.chat.size>=3},"card-review-chat.png")

        val photos=app.cardPages(base)
        check(photos.single().photoVersions.size==1 && photos.sameMaskLayout(app.cardPages(base)))
        val area=Rect(470f,180f,625f,395f)
        // Recipient-side streams for a middle page and for the full batch.
        // The masks belong to the original pages even if only one file is sent.
        for(portrait in listOf(false,true)) {
            val cards=listOf("不公开的开头","只分享这一页","私人的后记").mapIndexed { index,caption ->
                base.copy(text=caption,photos=emptyList(),page=index+1,total=3,portrait=portrait)
            }
            val boxes=List(3) { i -> listOf(Rect(100f+i*200,100f,190f+i*200,155f)) }
            fun output(chooser:Intent)=checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            suspend fun matches(uri:android.net.Uri,content:CardContent,i:Int){
                val png=checkNotNull(app.contentResolver.openInputStream(uri)).use{checkNotNull(BitmapFactory.decodeStream(it))}
                try {
                    val bitmap=app.cardBitmap(content)
                    try {
                        val expected=coveredCopy(bitmap,boxes[i])
                        try {check(png.sameAs(expected))} finally {expected.recycle()}
                    } finally {bitmap.recycle()}
                } finally {png.recycle()}
            }
            val current=output(app.sharePages(cards,boxes,CardShareScope.Current(1)))
            check(current.action==Intent.ACTION_SEND && current.type=="image/png" && !current.hasExtra(Intent.EXTRA_TEXT))
            val clip=checkNotNull(current.clipData)
            check(clip.itemCount==1 && current.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
            val only=checkNotNull(current.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
            check(only==clip.getItemAt(0).uri && only.lastPathSegment!!.endsWith("-001.png"))
            matches(only,cards[1].copy(page=1,total=1),1)
            val all=output(app.sharePages(cards,boxes,CardShareScope.All))
            val uris=checkNotNull(all.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM))
            check(all.action==Intent.ACTION_SEND_MULTIPLE && uris.size==3 && all.clipData?.itemCount==uris.size)
            uris.forEachIndexed { i,uri->
                check(uri==all.clipData!!.getItemAt(i).uri)
                matches(uri,cards[i],i)
            }
            for(index in listOf(-1,cards.size)){
                check(runCatching{app.sharePages(cards,boxes,CardShareScope.Current(index))}.exceptionOrNull() is CardChanged)
            }
            check(runCatching{app.sharePages(cards,boxes.drop(1),CardShareScope.Current(1))}.exceptionOrNull() is CardChanged)
        }
        val covers=CardMasks(pages.maskVersion(key),pages.size)
        covers.areas.first().add(area)
        covers.areas.last().add(Rect(0f,10f,540f,253f))
        val restored=CardMasks.restore(covers.save().cardParcel())
        check(restored.matches(pages.maskVersion(key),pages.size))
        check(restored.areas.map{it.toList()}==covers.areas.map{it.toList()} && restored.protected)
        check(!restored.matches(pages.maskVersion("another"),pages.size))
        check(!restored.matches(pages.maskVersion(key),pages.size-1))
        check(!restored.matches(pages.reversed().maskVersion(key),pages.size))
        val bad=CardMasks.restore(covers.save().apply { putFloatArray("boxes",floatArrayOf(2f,1f)) })
        check(bad.protected && bad.areas.isEmpty() && !bad.matches(covers.version,pages.size))
        repeat(256){covers.areas.last().add(area)}
        val overflow=CardMasks.restore(covers.save().cardParcel())
        check(overflow.protected && overflow.areas.isEmpty())
        val single=CardMasks(photos.maskVersion(key),1)
        single.areas.single().add(area)
        val same=CardMasks.restore(single.save().cardParcel())
        check(same.matches(photos.maskVersion(key),1))
        check(!same.matches(listOf(photos.single().copy(text="新字")).maskVersion(key),1))
        check(!same.matches(listOf(photos.single().copy(portrait=true)).maskVersion(key),1))
        val without=CardMasks.restore(CardMasks().save().cardParcel())
        check(!without.protected)
        val chooser=app.sharePages(photos,same.areas)
        val intent=checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        val uri=checkNotNull(intent.clipData).getItemAt(0).uri
        val flat=checkNotNull(app.contentResolver.openInputStream(uri)).use{checkNotNull(BitmapFactory.decodeStream(it))}
        try {
            check(flat.getPixel(525,270)==0xff41454c.toInt())
            check(android.graphics.Color.red(flat.getPixel(390,270))>140)
        } finally {flat.recycle()}

        // Simulate replacement after preview. The photo still has exactly
        // the same ID and dimensions; old masks are not safe to reuse.
        val folder=File(root,"story-cards")
        val published=folder.listFiles().orEmpty().toSet()
        app.photos.original(ref).writeBytes(solid(0xff205eaf.toInt()))
        val next=app.cardPages(base)
        check(!same.matches(next.maskVersion(key),1))
        check(!photos.sameMaskLayout(next))
        val prefix=base.copy(text="第一页",photos=emptyList())
        var delivered=false
        val stale=runCatching{
            app.sharePages(listOf(prefix)+photos,listOf(emptyList(),listOf(area))){delivered=true}
        }
        check(stale.exceptionOrNull() is CardChanged && !delivered && folder.listFiles().orEmpty().toSet()==published)
        val stalePage=runCatching{
            app.sharePages(listOf(prefix)+photos,listOf(emptyList(),listOf(area)),CardShareScope.Current(1)){delivered=true}
        }
        check(stalePage.exceptionOrNull() is CardChanged && !delivered && folder.listFiles().orEmpty().toSet()==published)
        val late=runCatching{app.sharePages(next,listOf(emptyList())){throw CardChanged()}}
        check(late.exceptionOrNull() is CardChanged && folder.listFiles().orEmpty().toSet()==published)
        Unit
    } finally {
        prefs.forEach{targetContext.deleteSharedPreferences(it)}
        root.deleteRecursively()
    }
}
