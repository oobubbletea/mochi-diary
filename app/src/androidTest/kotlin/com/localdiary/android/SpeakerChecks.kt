package com.localdiary.android

import android.app.Instrumentation
import android.graphics.*
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.Composable
import com.localdiary.android.data.*
import java.io.File
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking

internal fun groupSample(dark:Boolean=false,names:Boolean=true,radius:Float=10f,secondName:String="阿禾"):Bitmap {
    val b=Bitmap.createBitmap(960,1380,Bitmap.Config.ARGB_8888)
    val c=Canvas(b)
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    c.drawColor(if(dark)0xff171717.toInt() else 0xffededed.toInt())
    p.textSize=32f;p.color=Color.GRAY;c.drawText("15:40",440f,90f,p)
    fun bubble(s:String,y:Int,nick:String,kind:Int){
        val mine=kind==2
        val x=if(mine)810f-38f*s.length-58f else 150f
        val top=y.toFloat()
        val accent=listOf(0xff638fab,0xffa45c54,0xff978fc1)[kind].toInt()
        val l=if(mine)836f else 28f
        val t=if(mine || !names)top else top-44f
        p.color=listOf(0xffbfdaef,0xfff8d2b7,0xffded6fd)[kind].toInt()
        c.drawRoundRect(l,t,l+96,t+96,radius,radius,p)
        p.color=accent
        c.drawCircle(l+48,t+48,31f,p)
        p.color=Color.WHITE
        c.drawCircle(l+38,t+44,4f,p);c.drawCircle(l+58,t+44,4f,p)
        if(names && !mine) {
            p.textSize=29f;p.color=if(dark)0xff909090.toInt() else 0xff777777.toInt()
            c.drawText(nick,x+2,top-17,p)
        }
        p.textSize=38f
        p.color=if(mine)0xff95ec69.toInt() else if(dark)0xff303030.toInt() else Color.WHITE
        c.drawRoundRect(x,top,x+38*s.length+58,top+96,10f,10f,p)
        p.color=if(dark && !mine)Color.WHITE else Color.BLACK
        c.drawText(s,x+29,top+61,p)
    }
    bubble("明天一起去海边吗",200,"小夏",0)
    bubble("我带相机",400,secondName,1)
    bubble("好呀",590,"",2)
    bubble("我想拍日落",800,"小夏",0)
    bubble("那我们早点去",1000,secondName,1)
    bubble("五点见",1200,"小夏",0)
    return b
}

internal fun Instrumentation.verifySpeakers(app:DiaryApplication,db:DiaryDatabase,
    show:(@Composable ()->Unit)->Unit,click:(String)->Unit,shot:(String)->Unit,series:Boolean=false,await:(String)->AccessibilityNodeInfo){
    fun tap(label:String) {
        click(label)
        // Let the previous dialog release focus before acting on its replacement.
        waitForIdleSync()
    }
    val friends=listOf(Person("a","夏天",listOf("小夏")),Person("b","林禾"))
    runBlocking{ friends.forEach{db.personal().save(it)};checkScreenshotConversation(app.assets) }
    val bitmap=groupSample()
    File(app.cacheDir,"ease-sample.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    val rows=runBlocking{readChatScreen(bitmap,app.assets)}
    check(rows.map{it.nick}==listOf("小夏","阿禾",null,"小夏","阿禾","小夏")){"labels: $rows"}
    check(rows.map{it.line.mine}==listOf(false,false,true,false,false,false))
    val scan=groupSpeakers(bitmap,rows)
    check(scan.speakers.map{it.indices}==listOf(listOf(0,3,5),listOf(1,4))){"groups: "+scan.speakers}
    check(scan.suggestions(friends)==listOf(ChatMember("a","夏天"),null))
    check(scan.suggestions(friends+Person("c","小夏")).all{it==null})
    val collision=groupSpeakers(bitmap,rows.map{it.copy(nick="小夏")})
    check(collision.speakers.size==2 && collision.suggestions(friends).all{it==null})
    val link=mapOf(1 to ChatMember("b","林禾"))
    check(scan.newAlias(1,friends,link,emptyMap())==("b" to "阿禾"))
    check(scan.newAlias(1,friends,emptyMap(),emptyMap())==null)
    check(scan.newAlias(1,friends,link,mapOf(1 to ChatMember("a","夏天")))==null)
    check(scan.newAlias(1,friends+Person("c","阿禾"),link,emptyMap())==null)
    check(collision.newAlias(1,listOf(friends[1]),link,emptyMap())==null)
    val sameIcon=groupSpeakers(bitmap,listOf(rows.first(),rows.first().copy(nick="阿禾")))
    check(sameIcon.speakers.size==2)
    bitmap.recycle()
    val flat=groupSample(names=false)
    val zipped=ByteArrayOutputStream().also{flat.compress(Bitmap.CompressFormat.JPEG,85,it)}.toByteArray()
    flat.recycle()
    val compressed=BitmapFactory.decodeByteArray(zipped,0,zipped.size)
    val noNames=runBlocking{readChatScreen(compressed,app.assets)}
    check(noNames.all{it.nick==null}){"false name: $noNames"}
    val anonymous=groupSpeakers(compressed,noNames)
    check(anonymous.speakers.map{it.indices}==scan.speakers.map{it.indices}){"avatar grouping: $noNames"}
    check(anonymous.newAlias(1,friends,link,emptyMap())==null)
    compressed.recycle()
    val dark=groupSample(dark=true)
    val night=runBlocking{readChatScreen(dark,app.assets)}
    check(night.map{it.nick}==rows.map{it.nick}){"night: $night"}
    dark.recycle()
    var selected:List<ChatLine>?=null
    show{ScreenshotReview(scan,{}){selected=it}}
    await("夏天");shot("suggestions")
    tap("关联发言人 2");tap("林禾");await("林禾")
    fun checked(label:String="记住这个昵称"):Boolean{
        var node=await(label)
        while(!node.isCheckable)node=checkNotNull(node.parent)
        return node.isChecked
    }
    check(checked())
    val avatar="记住这个头像 · 阿禾"
    check(checked(avatar))
    shot("both")
    check(runBlocking{db.personal().person("b")}==friends[1])
    tap("记住这个昵称")
    check(!checked() && checked(avatar))
    tap(avatar);tap("记住这个头像 · 小夏")
    check(!checked(avatar))
    tap("查看 3 句");shot("mapped")
    tap("确认发言人并继续")
    val lines=checkNotNull(selected)
    check(lines.map{it.author?.id}==listOf("a","b",null,"a","b","a") && lines[2].mine)
    check(scan.suggestions(runBlocking{db.personal().allPeople()})[1]==null)
    check(runBlocking{db.personal().allPeople()}==friends)
    show{ScreenshotReview(scan,{}){selected=it}}
    await("夏天")
    tap("查看 3 句")
    tap(lines[3].text);await("这句是谁说的");shot("change");tap("林禾")
    tap("关联发言人 1");tap("夏天")
    tap("确认发言人并继续")
    val split=checkNotNull(selected)
    check(split[3].author?.id=="b" && split[0].author?.id=="a" && split[5].author?.id=="a")

    // Only the system file picker is stubbed. Exercise URI decoding, recognition,
    // review, conversation editor and serialization exactly as for an imported PNG.
    val folder=File(app.cacheDir,"story-cards").apply{mkdirs()}
    val file=File.createTempFile("chat-", ".png",folder)
    val extra=if(series)File.createTempFile("chat2-", ".png",folder) else null
    try {
        if(extra==null)File(app.cacheDir,"ease-sample.png").copyTo(file,overwrite=true)
        else {
            // Two pages with the middle two messages in common, returned out of order.
            fun page(target:File,from:Float,to:Float) {
                val sample=groupSample()
                Canvas(sample).drawRect(0f,from,960f,to,Paint().apply{color=0xffededed.toInt()})
                target.outputStream().use{sample.compress(Bitmap.CompressFormat.PNG,100,it)}
                sample.recycle()
            }
            page(extra,930f,1380f)
            page(file,120f,535f)
        }
        val uri=androidx.core.content.FileProvider.getUriForFile(app,app.packageName+".cards",file)
        val owner=object:androidx.activity.result.ActivityResultRegistryOwner{
            override val activityResultRegistry=object:androidx.activity.result.ActivityResultRegistry(){
                override fun <I,O> onLaunch(requestCode:Int,contract:androidx.activity.result.contract.ActivityResultContract<I,O>,
                    input:I,options:androidx.core.app.ActivityOptionsCompat?) {
                    val result=android.content.Intent().setData(uri)
                    if(extra!=null){
                        val first=androidx.core.content.FileProvider.getUriForFile(app,app.packageName+".cards",extra)
                        result.clipData=android.content.ClipData.newRawUri("chat",uri).apply{addItem(android.content.ClipData.Item(first))}
                    }
                    dispatchResult(requestCode,android.app.Activity.RESULT_OK,result)
                }
            }
        }
        var saved:DiaryPhotoLayout?=null
        val chatId=java.util.UUID.randomUUID().toString()
        var deferred=DiaryLinks()
        show{
            androidx.compose.runtime.CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides owner){
                ConversationEditor(null,app.photos,null,{},{},stageHints={deferred=deferred.withChat(chatId,it)}){chat,title,scene,members->
                    saved=DiaryPhotoLayout(listOf(""),emptyList()).writeConversation(0,0,0,
                        chatId,chat,title,scene,members)
                }
            }
        }
        tap("识别聊天截图")
        if (series) {
            tap("下移")
            shot("chat-order")
            tap("放大第1张截图")
            await("1 / 2")
            tap("关闭")
            tap("开始识别")
        }
        var attempts=0
        while(true){
            try{await("夏天");break}catch(e:IllegalStateException){if(++attempts>=6)throw e}
        }
        tap("关联发言人 2");tap("林禾");tap("确认发言人并继续")
        await("聊天记录");waitForIdleSync();shot("imported")
        tap("插入日记")
        val chat=checkNotNull(saved).pieces().filterIsInstance<DiaryPiece.Conversation>().single()
        check(chat.messages==lines && chat.members.map{it.id}==listOf("a","b"))
        val keyA=checkNotNull(scan.speakers[0].key)
        val keyB=checkNotNull(scan.speakers[1].key)
        val summer=friends[0].copy(chatAvatars=listOf(keyA.encode()))
        val expected=friends[1].copy(aliases=listOf("阿禾"),chatAvatars=listOf(keyB.encode()))
        check(runBlocking{db.personal().allPeople()}==friends)
        val recovered=DiaryLinks.read(org.json.JSONObject(deferred.json().toString()))
        check(!recovered.empty && recovered==deferred)
        runBlocking{
            db.commitDiaryLinks("test","已删除对话",recovered)
            check(db.personal().allPeople()==friends)
            db.commitDiaryLinks("test",checkNotNull(saved).body,recovered)
        }
        check(runBlocking{db.personal().person("b")}==expected)
        runBlocking{db.rememberChatAliases(listOf("b" to "阿禾","a" to "阿禾","b" to "夏天"),listOf("b" to keyB))}
        val stored=runBlocking{db.personal().allPeople()}
        check(stored==listOf(summer,expected))
        check(expected.archiveRow().personRow()==expected)
        check(friends[1].archiveRow().personRow()==friends[1])
        check(anonymous.suggestions(stored).map{it?.id}==listOf("a","b")){"hidden nickname JPEG: "+anonymous.suggestions(stored)}
        val shared=summer.copy(chatAvatars=summer.chatAvatars+keyB.encode())
        check(anonymous.suggestions(listOf(shared,expected))[1]==null)
        check(scan.suggestions(listOf(shared,expected))[1]==null)
        val wrong=friends[0].copy(chatAvatars=listOf(keyB.encode()))
        check(scan.suggestions(listOf(wrong,expected.copy(chatAvatars=emptyList())))[1]==null)
        check(ChatAvatarKey.fromGrid(IntArray(100){Color.GRAY})==null)
        check(anonymous.suggestions(listOf(summer,friends[1]))[1]==null)
        val updated=friends[1].copy(chatAvatars=listOf(keyB.encode(),keyA.encode()))
        val one=anonymous.copy(speakers=anonymous.speakers.take(1))
        check(one.suggestions(listOf(updated)).single()?.id=="b")
        check(anonymous.copy(speakers=anonymous.speakers.takeLast(1)).suggestions(listOf(updated)).single()?.id=="b")
        show{ScreenshotReview(anonymous,{}){selected=it}}
        await("林禾");shot("avatar-only")
        val other=groupSample(dark=true)
        val next=try{groupSpeakers(other,night)}finally{other.recycle()}
        check(next.suggestions(runBlocking{db.personal().allPeople()})[1]==ChatMember("b","林禾"))
        show{ScreenshotReview(next,{}){selected=it}}
        await("林禾");shot("next-import")
        selected=null
        tap("确认发言人并继续")
        check(checkNotNull(selected).map{it.author?.id}==lines.map{it.author?.id})
        var removed:List<String>?=null
        show{PersonEditor(updated,{}, {_,_,_,_,_,_,forgotten->removed=forgotten},{})}
        await("记住的聊天头像");shot("avatar-editor")
        tap("移除聊天头像 1");tap("撤销");tap("移除聊天头像 2");tap("保存人物")
        check(removed==listOf(keyB.encode()))
        val after=updated.copy(chatAvatars=updated.chatAvatars-checkNotNull(removed).toSet())
        check(one.suggestions(listOf(after)).single()?.id=="b")
        check(anonymous.suggestions(listOf(after))[1]==null)
    }finally{file.delete();extra?.delete()}
}
