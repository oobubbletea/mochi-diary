package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Thought

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.localdiary.android.data.LocalPhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.YearMonth

internal enum class StripPose(val res:Int) {
    Snap(R.drawable.drink_booth_snap),
    Wave(R.drawable.drink_booth_wave),
    Flash(R.drawable.drink_booth_flash),
    Print(R.drawable.drink_booth_print),
    Run(R.drawable.drink_booth_run),
    Peek(R.drawable.drink_booth_peek),
    Roll(R.drawable.drink_booth_roll),
    Bud(R.drawable.drink_booth_bud),
    Dream(R.drawable.drink_booth_dream),
    Heart(R.drawable.drink_booth_heart),
    Toss(R.drawable.drink_booth_toss),
    Mail(R.drawable.drink_booth_mail),
    Doze(R.drawable.drink_booth_doze),
    Nap(R.drawable.drink_booth_nap),
    Wish(R.drawable.drink_booth_wish),
    Bloom(R.drawable.drink_booth_bloom),
    Music(R.drawable.drink_booth_music),
    Hum(R.drawable.drink_booth_hum)
}

internal enum class StripFriend(val title:String,val cover:StripPose,val paper:Int,vararg val scenes:StripPose) {
    Snap("拍一张", StripPose.Snap, 0xffedf3f5.toInt(),
        StripPose.Wave, StripPose.Flash, StripPose.Print, StripPose.Run, StripPose.Peek),
    Peek("探头", StripPose.Peek, 0xfff1f4eb.toInt(),
        StripPose.Peek, StripPose.Roll, StripPose.Wave, StripPose.Run, StripPose.Bud),
    Hug("抱心", StripPose.Heart, 0xfffcf0ef.toInt(),
        StripPose.Dream, StripPose.Heart, StripPose.Toss, StripPose.Mail, StripPose.Wave),
    Sleep("打盹", StripPose.Nap, 0xfff0eff7.toInt(),
        StripPose.Roll, StripPose.Doze, StripPose.Nap, StripPose.Dream, StripPose.Peek),
    Wish("摘星", StripPose.Wish, 0xfffff4de.toInt(),
        StripPose.Run, StripPose.Wish, StripPose.Dream, StripPose.Nap, StripPose.Wave),
    Bloom("开花", StripPose.Bloom, 0xffe9f4ec.toInt(),
        StripPose.Peek, StripPose.Bud, StripPose.Bloom, StripPose.Run, StripPose.Print),
    Music("听歌", StripPose.Music, 0xffe9f0fa.toInt(),
        StripPose.Music, StripPose.Hum, StripPose.Roll, StripPose.Wave, StripPose.Dream),
    Mail("寄信", StripPose.Mail, 0xfffcf1e7.toInt(),
        StripPose.Print, StripPose.Mail, StripPose.Toss, StripPose.Run, StripPose.Heart);
    val res get()=cover.res
}

private const val sceneGap=118

// The right edge belongs to the date. Peek rests on the next frame.
private fun Canvas.drawStripPose(context:android.content.Context,pose:StripPose,index:Int,top:Int,pen:Paint) {
    val x=when(index){0->150;1->435;2->285;3->132;else->415}
    val peek=pose==StripPose.Peek
    val w=if(peek) 180 else 136
    val y=top+if(peek) 2 else 0
    val sticker=checkNotNull(androidx.core.content.ContextCompat.getDrawable(context,pose.res)).mutate()
    save()
    clipRect(42,top,540,top+sceneGap)
    sticker.setBounds(x-w/2,y,x+w/2,y+w*8/9)
    sticker.draw(this)
    val tint=pen.color
    pen.color=0x60909b9b
    val direction=if(x<300) 1 else -1
    repeat(3){ i->
        drawCircle(x+direction*(86f+18*i),top+66f-i*4,4f-i*.7f,pen)
    }
    pen.color=tint
    restore()
}

internal fun stripSelection(pictures:List<DayPhoto>,count:Int):List<String> {
    val list=pictures.distinctBy{it.ref}.sortedWith(compareBy<DayPhoto>{it.source.day}.thenBy{it.order})
    val n=count.coerceIn(0,list.size)
    val days=list.groupBy{it.source.day}.values.toList()
    if(days.size>=n) return List(n){days[it*(days.size-1)/maxOf(1,n-1)].first().ref}
    val picks=days.map{it.first().ref}.toMutableSet()
    for(p in list)if(picks.size<n)picks.add(p.ref) else break
    return list.map{it.ref}.filter{it in picks}
}

// The default four picks span the whole month, so they need not be the first four of six.
internal data class StripFrames(
    val refs: List<String>,
    private val alternate: List<String> = emptyList(),
    private val owners: Map<String,String> = emptyMap()
) : java.io.Serializable {
    companion object {
        fun initial(pictures: List<DayPhoto>): StripFrames {
            val refs = stripSelection(pictures,4)
            return StripFrames(refs,owners=pictures.filter { it.ref in refs }.associate { it.ref to it.source.sourceKey })
        }
    }

    // A missing slot stays empty until the user replaces or removes it. In
    // particular, another record owning the same image can carry a different date.
    fun slots(pictures: List<DayPhoto>): List<DayPhoto?> {
        val selected = pictures.filter { it.ref in refs }.associateBy { it.ref }
        return refs.map { ref -> selected[ref]?.takeIf { matches(it) } }
    }

    private fun matches(photo:DayPhoto) =
        owners[photo.ref]?.let { it==photo.source.sourceKey } ?: true

    fun keep(remaining:List<DayPhoto>) = StripFrames(
        remaining.map { it.ref }, owners=remaining.associate { it.ref to it.source.sourceKey }
    )

    fun nextSize(available:Int) = when {
        refs.size > 4 -> 4
        refs.size < 4 -> minOf(4,available)
        else -> minOf(6,available)
    }

    fun switchSize(pictures: List<DayPhoto>): StripFrames {
        val count = nextSize(pictures.size)
        if (count == refs.size || slots(pictures).any { it==null }) return this
        val next = when {
            alternate.size == count && alternate.all { ref -> pictures.any { it.ref == ref && matches(it) } } -> alternate
            count == 4 && refs.size>4 -> refs.take(4)
            refs == stripSelection(pictures, 4) -> stripSelection(pictures, count)
            else -> (refs + stripSelection(pictures, count)).distinct().take(count)
        }
        return StripFrames(next, refs,pictures.filter {it.ref in next || it.ref in refs}.associate {it.ref to it.source.sourceKey})
    }

    fun replace(slot: Int, ref: String, owner:String?=null): StripFrames {
        if (slot !in refs.indices) return this
        if (refs[slot] == ref && (owner==null || owners[ref]==null || owners[ref]==owner)) return this
        val next = refs.toMutableList()
        val old = refs.indexOf(ref)
        if (old >= 0) next[old] = refs[slot]
        next[slot] = ref
        val pinned=owners.filterKeys {it in next}.toMutableMap()
        if(owner!=null)pinned[ref]=owner
        return StripFrames(next,owners=pinned)
    }
}

// A custom action belongs to the pair on either side of the gap. When empty
// slots are removed, keep intact pairs and use automatic art for new pairs.
internal fun retainedGapChoices(choices:List<String>,slots:List<DayPhoto?>):ArrayList<String> {
    val kept=slots.indices.filter { slots[it]!=null }
    return ArrayList(kept.zipWithNext { a,b-> if(b==a+1)choices.getOrNull(a).orEmpty() else "" })
}

internal fun stripFileName(month: YearMonth, topic: Boolean, showDates: Boolean) = when {
    topic -> "专题拍贴"
    showDates -> "拍贴-$month"
    else -> "拍贴"
}

internal suspend fun stripPrint(context:android.content.Context,photos:LocalPhotos,rows:List<DayPhoto>,
    month:YearMonth,friend:StripFriend,fill:Boolean,decorated:Boolean=true,duo:DuoStrip?=null,topic:Boolean=false,
    showDates:Boolean=true):Bitmap=withContext(Dispatchers.Default){
    require(rows.size in 1..6)
    val gap=if(duo==null)sceneGap else 158
    val pitch=414+if(decorated) gap else 46
    val h=(rows.size-1)*pitch+760
    val result=Bitmap.createBitmap(720,h,Bitmap.Config.ARGB_8888)
    try {
        val canvas=Canvas(result)
        canvas.drawColor(duo?.scene?.paper?.toInt() ?: friend.paper)
        val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        pen.color=0xff323a3c.toInt()
        pen.letterSpacing=.09f
        pen.textSize=36f
        pen.isFakeBoldText=true
        val dates=rows.map{it.source.day}
        val label=if(topic)"专题拍贴" else if(duo==null)"生活拍贴" else "双人拍贴"
        val title=if(!showDates) label
            else if(topic) stripSpan(dates)
            else if(duo==null)"%04d  /  %02d".format(java.util.Locale.ROOT,month.year,month.monthValue)
            else if(dates.min().year==dates.max().year)"${dates.min().year}  /  US" else "${dates.min().year} — ${dates.max().year}"
        canvas.drawText(title,46f,89f,pen)
        pen.isFakeBoldText=false
        pen.textSize=23f
        pen.color=0xff687471.toInt()
        pen.textAlign=Paint.Align.RIGHT
        canvas.drawText((if(showDates)"$label  ·  " else "")+rows.size+" 帧",673f,89f,pen)
        rows.forEachIndexed { i,photo->
            ensureActive()
            val bmp=photos.decode(photo.ref,1280) ?: throw MissingStripPhoto(photo.ref)
            val top=130f+i*pitch
            val box=RectF(42f,top,678f,top+414f)
            canvas.save()
            canvas.clipRect(box)
            canvas.drawColor(0xfffefdf9.toInt())
            val scales=listOf(box.width()/bmp.width,box.height()/bmp.height)
            val k=if(fill)scales.max() else scales.min()
            val dx=bmp.width*k/2f
            val dy=bmp.height*k/2f
            canvas.drawBitmap(bmp,null,RectF(360f-dx,box.centerY()-dy,360f+dx,box.centerY()+dy),pen)
            canvas.restore()
            bmp.recycle()
            val showScene=decorated && i<rows.lastIndex
            if(showScene) {
                if(duo!=null)duo.gap(i).draw(canvas,listOf(48f,246f,145f,58f,235f)[i],box.bottom,286f)
                else canvas.drawStripPose(context,friend.scenes[i],i,box.bottom.toInt(),pen)
            }
            if(showDates) {
                pen.textSize=if(showScene) 23f else 19f
                canvas.drawText("%02d  ·  %02d".format(java.util.Locale.ROOT,photo.source.day.monthValue,photo.source.day.dayOfMonth),677f,box.bottom+(if(showScene) gap/2+8f else 30f),pen)
            }
        }
        if(duo!=null)duo.draw(canvas,40f,h-176f,308f)
        else {
            val sticker=checkNotNull(androidx.core.content.ContextCompat.getDrawable(context,friend.res)).mutate()
            sticker.setBounds(38,h-192,236,h-16)
            sticker.draw(canvas)
            if(friend==StripFriend.Peek){
                pen.strokeWidth=3f
                canvas.drawLine(43f,h-73f,94f,h-73f,pen)
                canvas.drawLine(181f,h-73f,266f,h-73f,pen)
            }
        }
        pen.textSize=23f
        pen.letterSpacing=.14f
        pen.color=0xff536060.toInt()
        canvas.drawText("LITTLE MOMENTS",672f,h-84f,pen)
        result
    } catch(e:Throwable){result.recycle();throw e}
}

internal fun stripSpan(dates:List<java.time.LocalDate>):String {
    val start=YearMonth.from(dates.min())
    val end=YearMonth.from(dates.max())
    val fmt=java.time.format.DateTimeFormatter.ofPattern("yyyy.MM",java.util.Locale.ROOT)
    return if(start==end)start.format(fmt) else start.format(fmt)+" – "+end.format(fmt)
}

internal data class BoothStyle(
    val friend:StripFriend=StripFriend.Snap,
    val scene:DuoScene=DuoScene.CAMERA,
    val fill:Boolean=true,
    val decorated:Boolean=true,
    val showDates:Boolean=true
) : java.io.Serializable

// The photo list can briefly disappear during a refresh. Keep the edit, including
// its date visibility, but never leave a stale preview available for export.
@Composable internal fun BoothSession(
    pictures:List<DayPhoto>?,photos:LocalPhotos,month:YearMonth?=null,
    person:com.localdiary.android.data.Person?=null,topicId:String?=null,close:()->Unit
) {
    val holder=rememberSaveableStateHolder()
    val topic=topicId!=null
    if(pictures.isNullOrEmpty()) {
        val title=when { topic->"专题拍贴"; person!=null->"双人拍贴"; else->"拍贴机" }
        PanelPage(title,close) {
            if(pictures==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else JournalEmptyState(if(topic)"专题里还没有可用照片" else "没有可用照片","",JournalIcons.Photo)
        }
    } else holder.SaveableStateProvider(person?.id ?: month?.toString() ?: checkNotNull(topicId)) {
        val anchor=month ?: YearMonth.from((if(topic)pictures.first() else pictures.last()).source.day)
        PhotoBooth(pictures,anchor,photos,person,topicId,close)
    }
}

private data class StripPreview(val image:Bitmap,val files:List<PhotoFileStamp>)

@Composable private fun PhotoBooth(pictures:List<DayPhoto>,month:YearMonth,photos:LocalPhotos,person:com.localdiary.android.data.Person?,topicId:String?,close:()->Unit) {
    val context=LocalContext.current
    val db=LocalAnnualDatabase.current ?: (context.applicationContext as DiaryApplication).database
    val topic=topicId!=null
    var style by rememberSaveable(person?.id){mutableStateOf(BoothStyle())}
    val (friend,scene,fill,decorated,showDates)=style
    var gapEditor by rememberSaveable(person?.id){mutableStateOf(false)}
    var choices by rememberSaveable(person?.id){mutableStateOf<List<String>>(emptyList())}
    var frames by rememberSaveable {mutableStateOf(StripFrames.initial(pictures))}
    val refs=frames.refs
    val duo=remember(person,scene,choices,refs.size) { person?.let {
        val mine=context.getSharedPreferences("portrait",0).getString("me",null) ?: AvatarLook().encode()
        val overrides=choices.take(refs.lastIndex).mapIndexedNotNull { index,name->
            DuoScene.entries.find{it.name==name}?.let { index to it }
        }.toMap()
        DuoStrip(AvatarLook.decode(mine),AvatarLook.decode(it.avatar),scene,overrides)
    } }
    var broken by remember(pictures){mutableStateOf(emptySet<String>())}
    val available=remember(pictures,broken){if(broken.isEmpty())pictures else pictures.filterNot{it.ref in broken}}
    val slots=remember(available,frames){frames.slots(available)}
    val rows=slots.filterNotNull()
    val complete=rows.size==refs.size
    var slot by rememberSaveable {mutableIntStateOf(-1)}
    var zoom by rememberSaveable{mutableStateOf(false)}
    var failed by remember {mutableStateOf(false)}
    var refresh by remember{mutableIntStateOf(0)}
    val preview by key(rows,refs,friend,fill,decorated,duo,month,topicId,showDates,refresh){produceState<StripPreview?>(null){
        failed=false
        if(!complete){
            zoom=false
            gapEditor=false
            return@produceState
        }
        try{
            val files=photos.stripFiles(rows)
            val image=stripPrint(context,photos,rows,month,friend,fill,decorated,duo,topic,showDates)
            if(files==photos.stripFiles(rows))value=StripPreview(image,files)
            else { image.recycle();failed=true }
        }
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:MissingStripPhoto){broken=broken+e.ref}
        catch(_:Exception){failed=true}
    }}
    val print=preview?.image
    val files=preview?.files
    val verify:suspend ()->Boolean={
        val matches=try {
            files!=null && files==photos.stripFiles(rows) && db.boothSourcesMatch(rows,person,topicId)
        } catch(_:MissingStripPhoto){false}
        if(!matches)refresh++
        matches
    }
    val fileName=stripFileName(month,topic,showDates)
    PanelPage(if(topic)"专题拍贴" else if(duo==null)"拍贴机" else "双人拍贴",close,actions={PrintActions(print,fileName,verify)}) {
        FeatureTip(Tip.Booth)
        BoothEditor(photos,available,frames,print,failed,style,duo,
            onStyle={style=it},onFrames={frames=it},onChoose={slot=it},onGap={gapEditor=true},onZoom={zoom=true},
            onRemoveEmpty={
                choices=retainedGapChoices(choices,slots)
                frames=frames.keep(rows)
                slot=-1
            },onRetry={broken=emptySet();refresh++})
        if(complete && gapEditor && duo!=null && rows.size>1) GapEditor(duo,rows.lastIndex,decorated,{style=style.copy(decorated=it)},{gapEditor=false}){i,pose->
            choices=ArrayList(List(5){if(it==i)pose?.name.orEmpty() else choices.getOrNull(it).orEmpty()})
        }
        val enlarged=print
        if(zoom && enlarged!=null)PanelPage("拍贴预览",{zoom=false},actions={ PrintActions(enlarged,fileName,verify) }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
                Image(enlarged.asImageBitmap(),null,Modifier.fillMaxWidth().aspectRatio(enlarged.width.toFloat()/enlarged.height))
            }
        }
        if(slot in refs.indices && available.isNotEmpty()) PanelPage("更换第 ${slot+1} 张",{slot=-1}) {
            BoothChooser(photos,available,frames,slot) {
                frames=it
                slot=-1
            }
        }
    }
}

@Composable internal fun BoothEditor(
    photos:LocalPhotos,pictures:List<DayPhoto>,frames:StripFrames,image:Bitmap?,failed:Boolean,style:BoothStyle,duo:DuoStrip?,
    onStyle:(BoothStyle)->Unit,onFrames:(StripFrames)->Unit,onChoose:(Int)->Unit,onGap:()->Unit,onZoom:()->Unit,
    onRemoveEmpty:()->Unit={},onRetry:()->Unit={}
) {
    val refs=frames.refs
    val slots=remember(frames,pictures){frames.slots(pictures)}
    val missing=slots.indexOfFirst{it==null}
    val remaining=slots.count{it!=null}
    val canFill=pictures.size>remaining
    val (friend,scene,fill,decorated,showDates)=style
    val preview:@Composable (Modifier)->Unit={ modifier->
        Box(modifier.padding(vertical=8.dp),contentAlignment=Alignment.Center) {
            if(missing>=0 || failed) {
                Column(Modifier.verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Image(painterResource(R.drawable.drink_booth_peek),null,Modifier.size(68.dp))
                    if(missing>=0){
                        QuietText(if(refs.size-remaining==1)"第 ${missing+1} 张照片已不可用" else "${refs.size-remaining} 张照片已不可用")
                        if(canFill)TextButton({onChoose(missing)}){Text("补第 ${missing+1} 格")}
                        if(remaining>0)DeleteAction("移除空位",remove=onRemoveEmpty)
                        if(!canFill && remaining==0)TextButton(onRetry){Text("重新读取")}
                    } else {
                        QuietText("照片暂时无法读取")
                        TextButton(onRetry){Text("重新读取")}
                    }
                }
            } else if(image!=null) Image(image.asImageBitmap(),"拍贴预览",Modifier.fillMaxSize().clickable(onClickLabel="放大预览",onClick=onZoom),contentScale=ContentScale.Fit)
            else CircularProgressIndicator()
        }
    }
    val tools:@Composable ColumnScope.()->Unit={
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            Row(Modifier.clip(CircleShape).toggleable(showDates,role=Role.Checkbox){onStyle(style.copy(showDates=it))}
                .heightIn(min=48.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                JournalSelectionMark(showDates)
                Text("显示日期",style=MaterialTheme.typography.labelLarge)
            }
            if(refs.size>1 && duo!=null) TextButton(onClick=onGap,enabled=missing<0){
                Text("格间动作")
            } else if(refs.size>1) TextButton({onStyle(style.copy(decorated=!decorated))}){
                Text(if(decorated)"隐藏格间团子" else "显示格间团子")
            }
            val next=frames.nextSize(pictures.size)
            if(missing<0 && next!=refs.size) TextButton({onFrames(frames.switchSize(pictures))}) {
                Text("换成 $next 格")
            }
            TextButton({onStyle(style.copy(fill=!fill))}){Text(if(fill)"完整显示" else "铺满画面")}
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).align(Alignment.CenterHorizontally),
            horizontalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally)) {
            slots.forEachIndexed { i,photo->
                val tile=Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                if(photo==null) {
                    Box(tile.background(DateWash).semantics{contentDescription="第 ${i+1} 格空位"}
                        .clickable(enabled=canFill,onClickLabel="补第 ${i+1} 格"){onChoose(i)},contentAlignment=Alignment.Center){
                        JournalIcon(if(canFill)JournalIcons.Plus else JournalIcons.Photo,null,Modifier.size(20.dp),tint=DateAccent)
                    }
                } else key(photo.ref) {
                    PhotoThumbnail(photos,photo.ref,tile.semantics { contentDescription="第 ${i+1} 张" }
                        .clickable(onClickLabel="更换第${i+1}张"){onChoose(i)})
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(duo!=null) DuoScene.entries.forEach { pose ->
                DuoOption(duo,pose,scene==pose,Modifier.width(94.dp)){onStyle(style.copy(scene=pose))}
            } else StripFriend.entries.forEach { art->
                Column(Modifier.width(80.dp).clip(RoundedCornerShape(16.dp)).background(if(friend==art) CardPaper else Color.Transparent)
                    .selectable(selected=friend==art,onClick={onStyle(style.copy(friend=art))}).padding(vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Image(painterResource(art.res),null,Modifier.size(48.dp))
                    Text(art.title,style=MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Reserve space for the preview even if large text makes the controls taller than the window.
        val short=maxHeight<350.dp || (maxHeight<410.dp && LocalDensity.current.fontScale>=1.5f)
        if(short && maxWidth>=340.dp) {
            Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                preview(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(2f).verticalScroll(rememberScrollState()),content=tools)
            }
        } else if(short) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                preview(Modifier.fillMaxWidth().height(172.dp))
                tools()
            }
        } else {
            Column(Modifier.fillMaxSize()){
                preview(Modifier.weight(1f).fillMaxWidth())
                tools()
            }
        }
    }
}

@Composable internal fun BoothChooser(
    photos:LocalPhotos,pictures:List<DayPhoto>,frames:StripFrames,slot:Int,onPick:(StripFrames)->Unit
) {
    val refs=frames.refs
    val current=refs[slot]
    val slots=remember(pictures,frames){frames.slots(pictures)}
    val filling=slots[slot]==null
    val preview = rememberPhotoPreview(photos, { ref ->
        val picture = pictures.firstOrNull { it.ref==ref }
        val old = refs.indexOf(ref)
        PreviewCheck(ref==current, enabled=picture!=null && (!filling || old<0),
            label=if(old>=0)"已选为第 ${old+1} 张" else "换到第 ${slot+1} 张") {
            if (picture!=null) onPick(frames.replace(slot,ref,picture.source.sourceKey))
        }
    }) { pictures.map { it.ref } }
    val initial=remember(pictures,current){pictures.indexOfFirst{it.ref==current}.coerceAtLeast(0)}
    // Only seed a new chooser. Restoring after rotation should keep the user's scroll position.
    val grid=rememberLazyGridState(initialFirstVisibleItemIndex=initial)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxTile=maxHeight.coerceIn(88.dp,144.dp)
        val columns=kotlin.math.ceil(maxWidth/maxTile).toInt().coerceAtLeast(3)
        LazyVerticalGrid(GridCells.Fixed(columns),state=grid,horizontalArrangement=Arrangement.spacedBy(6.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp)) {
            items(pictures.size,key={pictures[it].ref}){i->
                val photo=pictures[i]
                val old=slots.indexOfFirst {it?.ref==photo.ref}
                val active=old==slot
                val action=when {
                    active->"保留第 ${slot+1} 张"
                    filling && old>=0->"已选为第 ${old+1} 张"
                    old>=0->"与第 ${old+1} 张互换"
                    else->"换到第 ${slot+1} 张"
                }
                val shape=RoundedCornerShape(12.dp)
                Box(Modifier.aspectRatio(1f).clip(shape)
                    .semantics { contentDescription="照片 ${i+1}"; selected=active }
                    .clickable(enabled=!filling || old<0,onClickLabel=action){onPick(frames.replace(slot,photo.ref,photo.source.sourceKey))}
                    .then(if(active)Modifier.border(2.dp,DateAccent,shape).padding(4.dp) else Modifier)) {
                    PhotoThumbnail(photos,photo.ref,Modifier.fillMaxSize().clip(RoundedCornerShape(if(active)8.dp else 12.dp)))
                    PhotoPreviewButton("照片 ${i+1}") { preview(photo.ref) }
                    if(old>=0) {
                        Box(Modifier.padding(6.dp).background(if(active)DateAccent else CardPaper,CircleShape)
                            .sizeIn(minWidth=26.dp,minHeight=26.dp).padding(horizontal=5.dp),contentAlignment=Alignment.Center) {
                            Text((old+1).toString(),Modifier.clearAndSetSemantics {},style=MaterialTheme.typography.labelLarge,
                                color=if(active)CardPaper else Ink)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun DuoOption(duo:DuoStrip,pose:DuoScene,selected:Boolean,modifier:Modifier,choose:()->Unit) {
    val sticker=remember(duo.me,duo.friend,pose) {
        Bitmap.createBitmap(288,162,Bitmap.Config.ARGB_8888).also {duo.copy(scene=pose).draw(Canvas(it),0f,2f,288f)}
    }
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(if(selected) DateWash else Color.Transparent)
        .selectable(selected=selected,onClick=choose).padding(vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Image(sticker.asImageBitmap(),null,Modifier.width(82.dp).height(48.dp))
        Text(pose.label,style=MaterialTheme.typography.labelMedium,color=if(selected)DateAccent else Ink,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable private fun GapEditor(duo:DuoStrip,count:Int,visible:Boolean,show:(Boolean)->Unit,close:()->Unit,
                                  setPose:(Int,DuoScene?)->Unit) {
    JournalFormSheet("格间动作",close,actions={ConfirmAction("完成",onClick=close)}) {
        GapOptions(duo,count,visible,show,setPose)
    }
}

@Composable internal fun GapOptions(duo:DuoStrip,count:Int,visible:Boolean,show:(Boolean)->Unit,
                                    setPose:(Int,DuoScene?)->Unit) {
    if(count<=0)return
    // Retain the preferred gap when a shorter strip temporarily has fewer photos.
    var preferred by rememberSaveable {mutableIntStateOf(0)}
    val index=preferred.coerceIn(0,count-1)
    val grid=rememberLazyGridState()
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val split=visible && maxHeight<240.dp && maxWidth>=432.dp
        val controlsWidth=if(split)(maxWidth-12.dp)/2 else maxWidth
        val scale=LocalDensity.current.fontScale
        val controls:@Composable ()->Unit={
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(visible,role=Role.Switch,onValueChange=show),
                verticalAlignment=Alignment.CenterVertically) {
                Text("显示格间团子",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                if(visible && index in duo.overrides) IconButton({setPose(index,null)}){
                    JournalIcon(JournalIcons.Reset,"恢复自动搭配",Modifier.size(19.dp),tint=DateAccent)
                }
                JournalToggle(visible,null)
            }
            if(visible && count>1) {
                if(controlsWidth>=maxOf(48.dp,25.dp*scale)*count+14.dp) {
                    JournalSegments((0 until count).toList(),index,{"${it+1}–${it+2}"}){preferred=it}
                } else {
                    Row(Modifier.fillMaxWidth().background(QuietSurface,CircleShape),
                        horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                        IconButton({preferred=index-1},enabled=index>0) {
                            JournalIcon(JournalIcons.Chevron,"上一组",Modifier.size(18.dp).rotate(90f))
                        }
                        Text("${index+1}–${index+2}",style=MaterialTheme.typography.labelLarge,color=DateAccent)
                        IconButton({preferred=index+1},enabled=index<count-1) {
                            JournalIcon(JournalIcons.Chevron,"下一组",Modifier.size(18.dp).rotate(-90f))
                        }
                    }
                }
            }
        }
        val poses:@Composable (Modifier)->Unit={modifier->
            val current=duo.gap(index).scene
            LaunchedEffect(index,current,index in duo.overrides,maxWidth,maxHeight){
                withFrameNanos { }
                val viewport=grid.layoutInfo
                val tile=viewport.visibleItemsInfo.firstOrNull {it.index==current.ordinal}
                if(tile==null || tile.offset.y<viewport.viewportStartOffset ||
                    tile.offset.y+tile.size.height>viewport.viewportEndOffset) grid.scrollToItem(current.ordinal)
            }
            LazyVerticalGrid(GridCells.Adaptive(maxOf(86.dp,52.dp*scale)),modifier,state=grid,
                horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(DuoScene.entries.size,key={DuoScene.entries[it].name}){i->
                    val pose=DuoScene.entries[i]
                    DuoOption(duo,pose,pose==current,Modifier.fillMaxWidth()){setPose(index,pose)}
                }
            }
        }
        val spacing=Arrangement.spacedBy(12.dp)
        if(split) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=spacing,verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=spacing){controls()}
                poses(Modifier.weight(1f))
            }
        } else {
            val limit=if(visible)maxHeight*.55f else maxHeight
            Column(Modifier.fillMaxWidth(),verticalArrangement=spacing){
                Column(Modifier.fillMaxWidth().heightIn(max=limit).verticalScroll(rememberScrollState()),
                    verticalArrangement=spacing){controls()}
                if(visible)poses(Modifier.fillMaxWidth().weight(1f,fill=false).heightIn(max=360.dp))
            }
        }
    }
}
