package com.localdiary.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*

import android.content.Intent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import java.io.File

internal data class CardContent(val text:String,val photos:List<String>,val date:String?,val place:String?,
    val moods:List<Mood>,val mascot:Boolean,val chat:List<ChatLine>,val partner:String?,
    val stamp:CardStamp=CardStamp(CardDesign.DiaryOrdinary),val page:Int=1,val total:Int=1,val portrait:Boolean=false,
    val photoVersions:List<String> = emptyList())

// A different stamp changes the decoration only. A new template, text, photo
// order or page break can put private pixels at different coordinates.
internal fun List<CardContent>.sameMaskLayout(next:List<CardContent>) =
    size==next.size && indices.all { i->this[i].copy(stamp=next[i].stamp)==next[i] }

// If a diary changes while the composer is open, the previous row number
// may now belong to an entirely different conversation.
internal fun List<MatchResult>.selectedCardChat(id:String?) =
    if(id==null)null else singleOrNull{it.groupValues[1]==id}

// A chat edit keeps the block ID. The user's consent covers the selected
// conversation, including its old name, rather than any future replacement.
internal fun List<MatchResult>.reviewedCardChat(id:String?,version:String?)=
    selectedCardChat(id)?.takeIf{version!=null && versionOf(it.value)==version}

internal fun Context.paintSprite(canvas:Canvas,id:Int,box:RectF,frame:Int=0) {
    val sheet=android.graphics.BitmapFactory.decodeResource(resources,id) ?: return
    val sx=(frame%6)*160
    val sy=(frame/6)*142
    canvas.save()
    canvas.clipRect(box.left+1,box.top+2,box.right-1,box.bottom-2)
    canvas.drawBitmap(sheet,android.graphics.Rect(sx,sy,sx+160,sy+142),box,Paint(Paint.FILTER_BITMAP_FLAG))
    canvas.restore()
    sheet.recycle()
}

internal fun Context.paintMood(canvas:Canvas,mood:Mood,x:Int,y:Int,size:Int) {
    if(mood.icon!=null)paintSticker(canvas,mood.icon,x,y,size)
    else DiaryFaceArt(mood.id).paint(canvas,x.toFloat(),y.toFloat(),size.toFloat())
}

internal fun Context.paintSticker(canvas:Canvas,id:Int,x:Int,y:Int,size:Int) {
    androidx.core.content.ContextCompat.getDrawable(this,id)?.mutate()?.apply { setBounds(x,y,x+size,y+size); draw(canvas) }
}

internal suspend fun DiaryApplication.cardBitmap(content:CardContent):Bitmap=withContext(Dispatchers.IO) {
    val ink=0xff242528.toInt()
    val grey=0xff686e75.toInt()
    val font=resources.getFont(R.font.oppo_sans_4)
    val serif=resources.getFont(R.font.noto_serif_sc)
    val commands=mutableListOf<(Canvas)->Unit>()
    val shortPage=content.portrait && content.chat.isEmpty() && content.photos.isEmpty() && content.text.length<=80
    var y=84
    fun addText(s:String,size:Float,color:Int,prose:Boolean=false,mine:Boolean?=null) {
        if(s.isBlank())return
        val brush=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {typeface=if(prose)serif else font;textSize=size;this.color=color}
        val width=if(mine==null) 876 else kotlin.math.ceil(StaticLayout.getDesiredWidth(s,brush).coerceIn(50f,650f)).toInt()
        val layout=brush.cardLayout(s,width,shortPage)
        val h=layout.height
        val top=y.toFloat()
        val left=if(mine==true) 978f-width-56 else 102f
        commands.add { c ->
            if(mine!=null) c.drawRoundRect(left,top,left+width+56,top+h+40,32f,32f,Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color=if(mine)0xffe3ede1.toInt() else 0xffeff0f2.toInt()
            })
            c.save()
            c.translate(left+if(mine==null)0 else 28,top+if(mine==null)0 else 20)
            layout.draw(c)
            c.restore()
        }
        y+=h+if(mine==null)40 else 60
        require(y<7900) {"卡片过长，请选短一些的片段"}
    }
    addText(listOfNotNull(content.date,content.place).joinToString("    ·    "),35f,grey)
    val work=if(shortPage)workNote(content.text)else null
    if(work==null) addText(content.text,47f,ink,true) else {
        addText(work.line,44f,ink)
        addText(content.text.substringAfter('\n',""),47f,ink,true)
    }
    val decoded=mutableListOf<Bitmap>()
    try {
        for((i,ref) in content.photos.withIndex()) {
            val bitmap=photos.decode(ref,1024) ?: throw CardChanged("照片暂时无法读取，请重新选图")
            decoded.add(bitmap)
            if(content.photoVersions.isNotEmpty() && bitmap.cardPixels()!=content.photoVersions.getOrNull(i))
                throw CardChanged("照片已变化，请重新预览并检查遮挡")
            val ratio=bitmap.width.toFloat()/bitmap.height
            val h=minOf(876/ratio,1350f)
            val w=h*ratio
            val rect=RectF(540-w/2,y.toFloat(),540+w/2,y+h)
            commands.add {c->
                c.save()
                c.clipPath(android.graphics.Path().apply {addRoundRect(rect,28f,28f,android.graphics.Path.Direction.CW)})
                c.drawBitmap(bitmap,null,rect,Paint(Paint.FILTER_BITMAP_FLAG))
                c.restore()
            }
            y+=h.toInt()+28
        }
        addText(content.partner.orEmpty(),35f,grey)
        content.chat.forEach {addText(it.text,42f,ink,true,it.mine)}
        val foot=y
        val height=maxOf(420,y+80+if(content.mascot)155 else if(content.moods.isNotEmpty())85 else 0)
        require(height<=8192) {"卡片过长，请减少文字或照片"}
        if(content.portrait) return@withContext portraitCard(content,foot,commands)
        val output=Bitmap.createBitmap(1080,height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(output)
        canvas.drawColor(0xffeff0f2.toInt())
        canvas.drawRoundRect(30f,30f,1050f,height-30f,58f,58f,Paint(Paint.ANTI_ALIAS_FLAG).apply {color=-1})
        commands.forEach {it(canvas)}
        if(content.total>1) canvas.drawText("${content.page} / ${content.total}",540f,height-55f,Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign=Paint.Align.CENTER;color=grey;textSize=24f;typeface=font
        })
        content.moods.forEachIndexed { i,m->paintMood(canvas,m,100+i*94,foot,86) }
        // A second copy inside the stamp would bypass the user's photo mask.
        if(content.mascot) content.stamp.draw(this@cardBitmap,canvas,795f,height-222f,null)
        output
    } finally {decoded.forEach {it.recycle()}}
}

internal suspend fun DiaryApplication.shareImage(bitmap:Bitmap,
    deliver:(suspend (Intent)->Unit)?=null):Intent=withContext(Dispatchers.IO) {
    val folder=File(cacheDir,"story-cards").apply {mkdirs()}
    folder.clearExpiredCards()
    val image=File.createTempFile("diary-",".png",folder)
    var delivered=false
    try {
        image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        ensureActive()
        val uri=FileProvider.getUriForFile(this@shareImage,packageName+".cards",image)
        val chooser=Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type="image/png"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData=android.content.ClipData.newUri(contentResolver,"日记卡片",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },"分享卡片")
        if(deliver!=null)withContext(Dispatchers.Main.immediate) {
            ensureActive()
            deliver(chooser)
            delivered=true
        }
        chooser
    } catch (failure: Throwable) {
        if(!delivered)image.delete()
        throw failure
    }
}

@Composable internal fun ShareCardAction(record:RevisitRecord,place:String?,moods:List<Mood>,weather:String?=null,meal:FoodDetails?=null) {
    var show by rememberSaveable(record.source.key){mutableStateOf(false)}
    var menu by remember{mutableStateOf(false)}
    var html by rememberSaveable(record.source.key){mutableStateOf(false)}
    Box {
        IconButton({menu=true}) {JournalIcon(JournalIcons.Share,"分享记录",Modifier.size(21.dp))}
        JournalActionMenu(menu,{menu=false}){
            JournalMenuOption("图片卡片",icon=JournalIcons.Photo){menu=false;show=true}
            JournalMenuOption("分享网页",icon=JournalIcons.Web){menu=false;html=true}
        }
    }
    if(html) StoryShare(listOf(record)){html=false}
    if(show) CardComposer(record,place,moods,weather,meal) {show=false}
}

@Composable internal fun CardComposer(record:RevisitRecord,place:String?,moods:List<Mood>,weather:String?=null,meal:FoodDetails?=null,close:()->Unit) {
    val context=LocalContext.current
    val app=context.applicationContext as DiaryApplication
    val op=rememberSaveOperation()
    val chats=remember(record.chats){record.chats.mapNotNull {conversationPattern.matchEntire(it)}}
    val images by key(record.photos){produceState<List<String>?>(null) {
        value=withContext(Dispatchers.IO) {record.photos.filter { app.photos.readableImage(it) }}
    }}
    val original=remember(record.excerpt,record.diary?.markdown){record.cardExcerpt()}
    val originalVersion=remember(original){versionOf(original)}
    var accepted by rememberSaveable(record.source.key){mutableStateOf(originalVersion)}
    val excerpt=rememberLongText("share-card/"+record.source.key,original)
    val maskInput=rememberLongText("share-card-words/"+record.source.key)
    val maskedWords=maskInput.value
    val text=excerpt.cardField().text
    var edited by rememberSaveable(record.source.key){mutableStateOf(false)}
    val editorScroll=rememberScrollState()
    val photoScroll=rememberLazyListState()
    var selectedPhotos by rememberSaveable(record.source.key) {mutableStateOf<List<String>>(emptyList())}
    val refs=remember(selectedPhotos,images){selectedPhotos.filter{it in images.orEmpty()}}
    var chatId by rememberSaveable(record.source.key) {mutableStateOf<String?>(null)}
    var chatVersion by rememberSaveable(record.source.key) {mutableStateOf<String?>(null)}
    var name by rememberSaveable(record.source.key) {mutableStateOf(false)}
    var portrait by rememberSaveable(record.source.key) {mutableStateOf(false)}
    val preferences=remember {app.getSharedPreferences("share-layout",0)}
    val designKey="design-"+record.source.type
    var date by rememberSaveable {mutableStateOf(preferences.getBoolean("date",true))}
    val placeVersion=remember(place){place?.takeIf{it.isNotBlank()}?.let(::versionOf)}
    var selectedPlace by rememberSaveable(record.source.key){mutableStateOf<String?>(null)}
    val location=placeVersion!=null && selectedPlace==placeVersion
    var mood by rememberSaveable {mutableStateOf(preferences.getBoolean("mood",true))}
    var mascot by rememberSaveable {mutableStateOf(preferences.getBoolean("mascot",true))}
    var pages by remember {mutableStateOf(emptyList<CardContent>())}
    var page by rememberSaveable(record.source.key){mutableIntStateOf(0)}
    var preview by remember {mutableStateOf<Bitmap?>(null)}
    var problem by remember {mutableStateOf<String?>(null)}
    val chat=remember(chats,chatId,chatVersion){chats.reviewedCardChat(chatId,chatVersion)}
    LaunchedEffect(chats,chatId,chat){
        if(chatId!=null && chat==null){
            chatId=null
            chatVersion=null
            name=false
            problem="对话有变化，请重新选择"
        }
    }
    LaunchedEffect(images,selectedPhotos){
        if(images!=null && selectedPhotos.size!=refs.size){
            selectedPhotos=ArrayList(refs)
            problem="部分照片已不可用，请重新核对"
        }
    }
    var picked by rememberSaveable(record.source.key){
        mutableStateOf(CardDesign.entries.firstOrNull {it.name==preferences.getString(designKey,null)})
    }
    val work=remember(text){ workNote(text)?.kind }
    val automatic=remember(record.source.key,record.source.date,date,refs.isNotEmpty(),chat!=null,mood,moods,weather,meal,work) {
        cardStamp(record.source.key,record.source.date.takeIf {date},refs.isNotEmpty(),chat!=null,
            if(mood)moods.firstOrNull()?.id else null,weather,meal,work)
    }
    val deleted=record.diary?.deletedAt!=null || record.moment?.deletedAt!=null
    val card=remember(text,refs,record.source.date,date,place,location,mood,moods,mascot,chat,name,picked,automatic,portrait){
        CardContent(text.trim(),refs,record.source.date.format(fullDateFormat).takeIf{date},place?.takeIf{location},
            if(mood)moods else emptyList(),mascot,chat?.let {conversationLines(it.groupValues[4])}.orEmpty(),
            chat?.groupValues?.get(2)?.takeIf{name},picked?.let { CardStamp(it) } ?: automatic,portrait=portrait)
    }
    val revision=remember(record.source.key,originalVersion,deleted,card,maskedWords,maskInput.unavailable){Any()}
    val latest by rememberUpdatedState(revision)
    var prepared by remember{mutableStateOf<Any?>(null)}
    val canPreview=!op.busy && !deleted && !excerpt.unavailable && !maskInput.unavailable && accepted==originalVersion &&
        refs.size==selectedPhotos.size && (text.isNotBlank() || refs.isNotEmpty() || card.chat.isNotEmpty())
    var covers by rememberSaveable(record.source.key,stateSaver=CardMasks.saver){mutableStateOf(CardMasks())}
    val masks=covers.areas
    var previewLayout by rememberSaveable(record.source.key){mutableStateOf<String?>(null)}
    val resuming=previewLayout!=null && preview==null
    var needsReview by rememberSaveable(record.source.key) { mutableStateOf(false) }
    val withPermission = rememberAlbumPermission()
    var saveRequested by remember { mutableStateOf(false) }
    var confirmShare by remember(preview,revision) { mutableStateOf<CardShareScope?>(null) }
    var drawingMask by remember(preview) { mutableStateOf(false) }
    fun invalidate(message:String?){
        // Preserve the more specific photo/chat warning. A changed excerpt
        // already asks for confirmation next to the text.
        if(message!=null) problem=message
        else if(problem==null && accepted==originalVersion && !excerpt.unavailable)
            problem="卡片内容已变化，请重新预览"
        preview=null
        previewLayout=null
        prepared=null
        confirmShare=null
    }
    if(preview!=null && prepared!==revision)LaunchedEffect(revision){invalidate(null)}
    fun send(target:CardShareScope, save:Boolean){
        val shown=preview ?: return
        if(op.busy || drawingMask || prepared!==latest || latest!==revision)return
        if(target is CardShareScope.Current && target.index!=page)return
        val batch=pages
        val rects=masks.map{it.toList()}
        fun verify() {
            if(latest!==revision || prepared!==revision || preview!==shown || rects!=covers.areas)throw CardChanged()
        }
        fun perform() {
            if (op.busy || drawingMask || prepared!==revision || latest!==revision || preview!==shown) return
            op.run(if(save)"保存失败，请重试" else "分享失败，请重试"){
                try {
                    verify()
                    if (save) {
                        val saved=app.saveInAlbum({verify()}) { write -> app.renderCardPages(batch,rects,target,write) }
                        val msg=if(saved.size==1)"已保存到相册" else "已保存 ${saved.size} 张到相册"
                        android.widget.Toast.makeText(context,msg,android.widget.Toast.LENGTH_SHORT).show()
                    } else app.sharePages(batch,rects,target){intent->
                        verify()
                        context.startActivity(intent)
                    }
                } catch(e:CardChanged){invalidate(e.message)}
            }
        }
        if(save)withPermission { perform() } else perform()
    }
    fun requestShare(target:CardShareScope, save:Boolean){
        if(needsReview){ saveRequested=save;confirmShare=target } else send(target,save)
    }
    confirmShare?.let { target ->
        val action=if(saveRequested)"保存" else "分享"
        val label=when(target){
            is CardShareScope.Current -> "确认${action}第 ${target.index+1} 页"
            CardShareScope.All -> if(pages.size>1)"确认${action}全部" else "确认$action"
        }
        JournalPrompt({confirmShare=null},
            title={Text("已重新检查遮挡了吗？")},
            text={Text("原来的遮挡已失效，这次只会保留预览中可见的遮挡。")},
            dismissButton={TextButton({confirmShare=null}){Text("返回检查")}},
            confirmButton={TextButton({confirmShare=null;send(target,saveRequested)}){Text(label)}})
    }
    fun turn(i:Int) {
        if(i !in pages.indices || op.busy || drawingMask || prepared!==latest)return
        op.run("载入失败，请重试") {
            try {
                val next=app.cardBitmap(pages[i])
                if(latest!==revision){next.recycle();throw CardChanged()}
                preview=next
                page=i
            } catch(e:CardChanged){invalidate(e.message)}
        }
    }
    fun prepare(restore:Boolean=false) {
        if(!canPreview || maskInput.unavailable || maskInput.value!=maskedWords)return
        op.run("卡片生成失败，请重试") {
            problem=null
            try {
                val all=app.cardPages(card,maskedWords)
                val layout=withContext(Dispatchers.Default){all.maskVersion(record.source.key)}
                val same=covers.matches(layout,all.size) && (pages.isEmpty() || pages.sameMaskLayout(all))
                // Only reopen the exact preview. Do not flash an unmasked page
                // while waiting for its photos, or after an incomplete restore.
                if(restore && (previewLayout!=layout || covers.protected && !same))
                    throw CardChanged("卡片有变化，请重新预览")
                val target=if((same || restore) && page in all.indices)page else 0
                val first=app.cardBitmap(all[target])
                if(latest!==revision){first.recycle();throw CardChanged()}
                if(!same) {
                    if(covers.protected) needsReview=true
                    covers=CardMasks(layout,all.size)
                }
                pages=all;page=target;prepared=revision;preview=first;previewLayout=layout
                if(!restore)preferences.edit().putBoolean("date",date).putBoolean("mood",mood)
                    .putBoolean("mascot",mascot).putString(designKey,picked?.name).apply()
            } catch(e:IllegalArgumentException) {problem=e.message}
            finally {if(preview==null)previewLayout=null}
        }
    }
    LaunchedEffect(resuming,images,canPreview){
        if(resuming && images!=null && !op.busy){
            if(canPreview)prepare(restore=true) else previewLayout=null
        }
    }
    val caption=if(preview==null && !resuming)"制作卡片" else "分享预览"
    val exit=editExit(edited && text.isNotBlank() && text!=original,op.busy,close)
    JournalPage(caption,{if(preview!=null || resuming){previewLayout=null;preview=null} else exit()},actions={
        if(resuming)Unit
        else if(preview==null) ConfirmAction("预览卡片",canPreview){prepare()}
        else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val enabled=!op.busy && !drawingMask && prepared===revision
            val count=pages.size
            val current=page
            for(save in listOf(true,false)) Box {
                val verb=if(save)"保存" else "分享"
                var choosing by remember(preview,revision){mutableStateOf(false)}
                RaisedIconAction({
                    if(count>1)choosing=true else requestShare(CardShareScope.All,save)
                },enabled=enabled) {
                    JournalIcon(if(save)JournalIcons.Download else JournalIcons.Share,
                        if(save)"保存到相册" else "分享",Modifier.size(21.dp))
                }
                if(count>1) JournalActionMenu(choosing && enabled,{choosing=false}) {
                    JournalMenuOption("只${verb}第 ${current+1} 页",icon=JournalIcons.Photo) {
                        choosing=false;requestShare(CardShareScope.Current(current),save)
                    }
                    JournalMenuOption("${verb}全部 $count 页",icon=JournalIcons.Stack) {
                        choosing=false;requestShare(CardShareScope.All,save)
                    }
                }
            }
        }
    },canDismiss=!op.busy) {
        if(op.busy || resuming)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(resuming)return@JournalPage
        (if(deleted)"这条记录已删除" else op.error ?: problem)?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        val ready=preview
        if(ready!=null) {
            key(page){MaskPreview(ready,masks[page],page,pages.size,needsReview,
                enabled=!op.busy,onDrawing={drawingMask=it},turn=::turn)}
        } else Column(Modifier.fillMaxWidth().verticalScroll(editorScroll),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            CardExcerpt(excerpt,original,accepted!=originalVersion,!op.busy,maskInput){
                accepted=originalVersion
                edited=excerpt.value!=original && excerpt.value.isNotBlank()
            }
            if(!images.isNullOrEmpty()) {
                PersonalLabel("照片  ·  已选 ${refs.size} / 4")
                fun canPick(ref:String) = !op.busy && (ref in refs || refs.size<4)
                fun pick(ref:String) {
                    if (canPick(ref)) selectedPhotos=ArrayList(if(ref in refs)refs-ref else refs+ref)
                }
                val peek = rememberPhotoPreview(app.photos, { ref ->
                    PreviewCheck(ref in refs, enabled=canPick(ref),
                        label=when { ref in refs -> "取消选择当前项"; refs.size>=4 -> "最多选择四张"; else -> "选择当前项" }) { pick(ref) }
                }) { images.orEmpty() }
                LazyRow(state=photoScroll,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(images.orEmpty()) {i,ref ->
                        Box(Modifier.size(90.dp).clip(RoundedCornerShape(14.dp))
                            .semantics{contentDescription="照片 ${i+1}";selected=ref in refs}
                            .clickable(enabled=canPick(ref)){ pick(ref) }) {
                            PhotoThumbnail(app.photos,ref,Modifier.fillMaxSize())
                            PhotoPreviewButton("照片 ${i+1}") { peek(ref) }
                            Box(Modifier.align(Alignment.TopEnd).padding(5.dp)){JournalSelectionMark(ref in refs)}
                        }
                    }
                }
            }
            if(chats.isNotEmpty()) PersonalLabel("选择一段对话")
            chats.forEachIndexed {i,c->
                JournalChoiceRow(c.groupValues[2].ifBlank {"对话 ${i+1}"},conversationLines(c.groupValues[4]).firstOrNull()?.text,
                    JournalIcons.Conversation,selected=chat===c) {
                    chatId=if(chat===c)null else c.groupValues[1]
                    chatVersion=if(chat===c)null else versionOf(c.value)
                    name=false
                }
            }
            JournalSegments(listOf(false,true),portrait,{if(it)"竖版 9:16" else "原版"},enabled=!op.busy){portrait=it}
            PersonalLabel("卡片上显示")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                CardOption("日期",date){date=!date}
                if(!place.isNullOrBlank()) CardOption("地点",location){selectedPlace=if(location)null else placeVersion}
                if(moods.isNotEmpty()) CardOption("心情",mood){mood=!mood}
                CardOption("团子",mascot){mascot=!mascot}
                if(!chat?.groupValues?.get(2).isNullOrBlank()) CardOption("对方称呼",name){name=!name}
            }
            if(mascot) CardStampPicker(automatic,picked) {picked=it}
        }
    }
}

@Composable private fun CardOption(label:String,selected:Boolean,toggle:()->Unit) {
    FilterChip(selected,toggle,{Text(label)},shape=CircleShape,border=null,
        colors=FilterChipDefaults.filterChipColors(containerColor=Paper,labelColor=SecondaryInk,
            selectedContainerColor=DateWash,selectedLabelColor=DateAccent),
        leadingIcon=if(selected){{JournalIcon(JournalIcons.Check,null,Modifier.size(14.dp),tint=DateAccent)}}else null)
}
