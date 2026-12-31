package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.*

import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.*
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint

internal enum class Medal(val title:String,val clue:String,val goal:Int,val pose:Pose,val trim:AvatarTrim) {
    Start("第一颗字","写下第一篇日记",1,Pose.Open,AvatarTrim.LEAF),
    Night("夜行动物","零点到凌晨四点前写下 10 篇日记",10,Pose.FightSleep,AvatarTrim.MOON),
    Tea("奶茶研究员","记录 10 个品牌的奶茶",10,Pose.Pearls,AvatarTrim.BOW),
    Map("到处晃悠","记录 10 个不同的地点",10,Pose.Lookup,AvatarTrim.CAP),
    Chatty("话好多呀","一天里写 10 条碎碎念",10,Pose.Fast,AvatarTrim.FLOWER),
    Film("胶卷洗好了","在记录里放进 36 张照片",36,Pose.HugPhoto,AvatarTrim.BERET),
    Reunion("又是我们","和同一个人标记 5 天见面",5,Pose.Seal,AvatarTrim.CHERRIES),
    Heat("快拿个勺子","有 3 天热化了",3,Pose.Typing,AvatarTrim.EARBUDS),
    Shower("带伞了吗","记录 7 个下雨天",7,Pose.Thinking,AvatarTrim.CLOUD),
    Snow("掌心有雪","记录第一个下雪天",1,Pose.Nap,AvatarTrim.SCARF),
    Voice("听见那天","给 3 张照片配上录音",3,Pose.Single,AvatarTrim.HEADPHONES),
    Dialog("你一句我一句","在日记里放进 5 段对话",5,Pose.Read,AvatarTrim.HEADPHONES),
    Early("太阳也没醒","早上五点到七点前写过碎碎念",1,Pose.Wake,AvatarTrim.TULIP),
    Table("乖乖吃饭","记过 20 餐",20,Pose.Rice,AvatarTrim.STAR),
    Coffee("醒了没","记录 12 杯咖啡",12,Pose.Hot,AvatarTrim.BOBBY_PIN),
    Return("还是老样子","同一杯饮品在同家店点过 5 次",5,Pose.Iced,AvatarTrim.SNAP_CLIP),
    Mix("满满一天","一天里日记、碎碎念和吃喝都写了",1,Pose.Books,AvatarTrim.BANDANA),
    Long("翻到下一页","一篇日记的正文写到一千字",1000,Pose.Flip,AvatarTrim.PEARL_STUDS),
    After("后来呢","给过去的记录写了 5 条评论",5,Pose.Pat,AvatarTrim.CAT),
    Color("五味杂陈","记过 5 种日记心情",5,Pose.Daydream,AvatarTrim.SHELL),
    Trip("风从远处来","有一天在 3 个不同的地点留下记录",3,Pose.Seek,AvatarTrim.SPORT),
    Quote("小事入册","把 5 条碎碎念引用进日记",5,Pose.Album,AvatarTrim.PLAIN_HEADBAND),
    Pages("攒够一本","写过 100 篇日记",100,Pose.Archive,AvatarTrim.DOG),
    Days("好多普通的日子","在 365 个不同的日子留下记录",365,Pose.Check,AvatarTrim.SPARKLES)
}

internal fun medalCounts(diaries:List<DiaryEntry>,thoughts:List<Thought>,food:List<Thought>,people:List<Person>,
                         photoCount:Int):Map<Medal,Int> {
    val drinks=food.filter { it.foodDetails.recordedKind==FoodKind.Drink }.map {it.foodDetails}
    val nights=diaries.count { Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).hour<4 }
    val days=diaries.groupBy { it.epochDay }
    val snippets=thoughts.groupBy { thoughtTime(it).toLocalDate().toEpochDay() }
    val meals=food.groupBy { thoughtTime(it).toLocalDate().toEpochDay() }
    val weather=weatherYear(diaries)
    val places=(diaries.map {it.epochDay to it.placeName}+(thoughts+food).map{thoughtTime(it).toLocalDate().toEpochDay() to it.placeName})
        .map { it.first to nameKey(it.second.orEmpty()) }.filter { it.second.isNotBlank() }.distinct()
    val linked=people.flatMap { it.meetings }.toSet()
    val meetings=if(linked.isEmpty())emptyMap() else personRecords(diaries,thoughts+food).filter{it.key in linked}.associate{it.key to it.date}
    val teas=drinks.filter {it.typeOfDrink==DrinkType.MilkTea}.mapNotNull {
        drinkShopKey(it.shopName).substringBefore('(').ifBlank {null}
    }.distinct()
    fun blocks(token:String)=diaries.sumOf { it.markdown.split(token).size-1 }
    return mapOf(
        Medal.Start to diaries.size, Medal.Night to nights, Medal.Tea to teas.size,
        Medal.Map to places.map{it.second}.distinct().size, Medal.Chatty to (snippets.values.maxOfOrNull{it.size} ?: 0),
        Medal.Film to photoCount, Medal.Reunion to (people.maxOfOrNull{ it.meetings.mapNotNull(meetings::get).distinct().size } ?: 0),
        Medal.Heat to (weather.counts["melt"] ?: 0),
        Medal.Shower to weather.rainDays,
        Medal.Snow to (weather.counts["snow"] ?: 0),Medal.Voice to blocks(DiaryPhotoLayout.voiceMarker),
        Medal.Dialog to blocks("<!-- diary-chat:"),Medal.Early to thoughts.count { thoughtTime(it).hour in 5..6 },
        Medal.Table to food.count { it.foodDetails.recordedKind==FoodKind.Meal },
        Medal.Coffee to drinks.count{it.typeOfDrink==DrinkType.Coffee},
        Medal.Return to (drinks.filter { it.shopName.isNotBlank() && it.drinkName.isNotBlank() }
            .groupingBy{ it.cupKey() }.eachCount().values.maxOrNull() ?: 0),
        Medal.Mix to days.keys.count { it in snippets && it in meals },
        Medal.Long to (diaries.maxOfOrNull {it.markdown.diaryPreview().count { ch->!ch.isWhitespace() }} ?: 0),
        Medal.After to diaries.sumOf{it.comments.size}+(thoughts+food).sumOf{it.comments.size},
        Medal.Color to diaries.flatMap {it.moods}.distinct().size,Medal.Trip to (places.groupingBy{it.first}.eachCount().values.maxOrNull() ?: 0),
        Medal.Quote to diaries.sumOf {d-> if(!d.markdown.contains("diary-moment"))0 else
            DiaryPhotoLayout.from(d.markdown,d.photos,d.photoOffsets).pieces().count {it is DiaryPiece.Moment && it.label=="碎碎念"} },
        Medal.Pages to diaries.size, Medal.Days to (days.keys+snippets.keys+meals.keys).size)
}

private val pastels=listOf(0xffe0eee6,0xffe4e5f3,0xfff7e7e0,0xffdfeef4,0xfff9edd4,0xfff0e3ef)

private fun NativeCanvas.memento(m:Medal,t:Float,p:Paint) {
    save()
    p.style=Paint.Style.FILL
    p.strokeCap=Paint.Cap.ROUND
    when(m) {
        Medal.Chatty,Medal.Dialog -> {
            translate(202f,43f+wave(t/2)*5)
            rotate(7f)
            p.color=0xff709581.toInt()
            drawRoundRect(0f,0f,90f,55f,25f,25f,p)
            drawPath(android.graphics.Path().apply {
                moveTo(18f,42f);quadTo(25f,50f,13f,66f);quadTo(36f,65f,44f,46f);close()
            },p)
            p.color=0xfffffcf0.toInt()
            for(i in 0..2) drawCircle(23f+i*22f,28f,6f+wave(t*2-i*.2f)*2,p)
        }
        Medal.Voice -> {
            translate(25f,209f)
            rotate(-6f)
            p.color=0xfffdf9ef.toInt()
            drawRoundRect(0f,0f,114f,68f,31f,31f,p)
            p.strokeWidth=8f;p.color=0xff658998.toInt()
            for(i in 0..6) {
                val h=4f+(3-kotlin.math.abs(3-i))*(3.4f+wave(t*2-i*.2f)*2f)
                drawLine(18f+13*i,34-h,18f+13*i,34+h,p)
            }
        }
        Medal.Early -> {
            translate(80f,235f+wave(t/2)*3)
            rotate(-10f+wave(t*3)*3)
            p.color=0xffdb916f.toInt()
            drawOval(-50f,-50f,-12f,-18f,p);drawOval(12f,-50f,50f,-18f,p)
            drawCircle(0f,0f,43f,p)
            p.color=0xfffff7dd.toInt()
            drawCircle(0f,0f,33f,p)
            p.color=0xff806259.toInt();p.strokeWidth=6f
            drawLine(0f,0f,0f,-22f,p);drawLine(0f,0f,5f,16f,p)
        }
        Medal.Snow -> {
            p.color=0xfffcfeff.toInt()
            for(i in 0..5) drawCircle(57f+i*36f,48f+((t*24+i*35)%66),if(i%2==0)5f else 7f,p)
        }
        Medal.Shower -> {
            p.color=0xff6c96b0.toInt()
            p.strokeWidth=6f
            for(i in 0..2) {
                val y=121f+(t*56+i*13)%32
                drawLine(37f+i*20,y,31f+i*20,y+14f,p)
            }
        }
        else -> Unit
    }
    restore()
}
internal fun drawMedal(c:NativeCanvas,size:Float,m:Medal,artist:MochiArtist,t:Float) {
    c.save()
    c.scale(size/320f,size/320f)
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    val bg=pastels[m.ordinal%pastels.size].toInt()
    p.color=bg
    c.drawCircle(160f,160f,137f,p)
    for(i in 0..19) {
        c.drawCircle(160f,31f,20f,p)
        c.rotate(18f,160f,160f)
    }
    p.style=Paint.Style.STROKE;p.strokeWidth=3f;p.color=0xccffffff.toInt()
    c.drawCircle(160f,160f,127f,p)
    p.style=Paint.Style.FILL
    fun glint(x:Float,y:Float,r:Float) {
        p.color=0xffe7ad52.toInt()
        c.save();c.translate(x,y);c.rotate(9f+wave(t/3)*7f)
        c.drawPath(android.graphics.Path().apply {
            moveTo(0f,-r);quadTo(2f,-2f,r*.82f,0f);quadTo(2f,2f,0f,r)
            quadTo(-2f,2f,-r*.82f,0f);quadTo(-2f,-2f,0f,-r)
        },p);c.restore()
    }
    c.save()
    c.translate(13f,29f)
    artist.outfit=Outfit(accessory=m.trim,cushion=Fabric.entries[m.ordinal%6],shell=Fabric.entries[(m.ordinal+2)%6])
    artist.paint(c,294f,261f,m.pose,t,night=m==Medal.Night,
        weather=when(m){Medal.Shower->"rain";Medal.Heat->"sun+melt";Medal.Snow->"snow+cold";else->null})
    c.restore()
    if(m!=Medal.Chatty && m!=Medal.Dialog) glint(242f,83f,12f+2*wave(t/2))
    if(m!=Medal.Voice && m!=Medal.Early) glint(68f,213f,8f)
    c.memento(m,t,p)
    c.restore()
}

@Composable private fun MedalArt(m:Medal,size:androidx.compose.ui.unit.Dp,play:Boolean=false) {
    val artist=remember(m){MochiArtist()}
    var t by remember(m){mutableFloatStateOf(1.55f)}
    LaunchedEffect(m,play) {
        if(play && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            repeat(125){ t=it*.04f;delay(40) }
        }
    }
    Canvas(Modifier.size(size)){drawIntoCanvas { drawMedal(it.nativeCanvas,this.size.minDimension,m,artist,t) }}
}

internal data class MedalBook(val earned:Set<Medal> = emptySet(),val new:List<Medal> = emptyList())
internal val LocalMedals=staticCompositionLocalOf { MedalBook() }

@Composable internal fun MedalShelf(close:()->Unit) {
    val earned=LocalMedals.current.earned
    var detail by remember {mutableStateOf<Medal?>(null)}
    PanelPage("小成就",close) {
        FeatureTip(Tip.Medals)
        LazyVerticalGrid(GridCells.Adaptive(96.dp),horizontalArrangement=Arrangement.spacedBy(9.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=14.dp)) {
            item(span={GridItemSpan(maxLineSpan)}){
                PanelCard { Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("收到了 ${earned.size} 枚",style=MaterialTheme.typography.titleLarge)
                        QuietText("不用打卡，偶尔会有新发现。")
                    }
                    MemoryCompanion(Pose.Seal,Modifier.width(94.dp))
                } }
            }
            items(Medal.entries.sortedByDescending { it in earned },key={it.name}) { m ->
                Column(Modifier.clip(personalCard).background(CardPaper).clickable {detail=m}.padding(vertical=12.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    if(m in earned) MedalArt(m,90.dp) else Box(Modifier.size(90.dp),contentAlignment=Alignment.Center){
                        Box(Modifier.size(68.dp).background(Color(pastels[m.ordinal%6]).copy(alpha=.65f),CircleShape),contentAlignment=Alignment.Center){
                            JournalIcon(JournalIcons.Envelope,"未拆封",Modifier.size(32.dp))
                        }
                    }
                    Text(if(m in earned)m.title else "小秘密  "+(m.ordinal+1).toString().padStart(2,'0'),style=MaterialTheme.typography.labelMedium,
                        color=if(m in earned)Ink else SecondaryInk,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        detail?.let { m->
            JournalOptionsSheet(if(m in earned) m.title else "小提示",{detail=null}) {
                Column(Modifier.fillMaxWidth().padding(bottom=20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    if(m in earned) MedalArt(m,216.dp,true) else MemoryCompanion(Pose.Read,Modifier.width(160.dp))
                    Text(m.clue,style=MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable internal fun monitorMedals(app:DiaryApplication, canShow:Boolean):MedalBook {
    val prefs=remember(app){app.getSharedPreferences("little-medals",0)}
    var book by remember {mutableStateOf(MedalBook())}
    LaunchedEffect(app) {
        val db=app.database
        combine(db.diaries().observeAll(),db.thoughts().observeAll(),db.thoughts().observeAll(true),db.personal().people()){d,n,f,p ->
            val refs=(d.flatMap { it.photos }+(n+f).flatMap { it.photos }).asSequence().distinct()
            var photos=if(Medal.Film.name in prefs.getStringSet("earned",null).orEmpty()) Medal.Film.goal else 0
            if(photos==0) for(ref in refs) {
                if(runCatching { app.photos.isImage(ref) }.getOrDefault(false)) photos++
                if(photos>=Medal.Film.goal) break
            }
            medalCounts(d,n,f,p,photos).filter { it.value>=it.key.goal }.keys
        }.flowOn(Dispatchers.IO).collect { eligible->
            val previous=prefs.getStringSet("earned",null)
            val known=Medal.entries.filterTo(mutableSetOf()) { it.name in previous.orEmpty() }
            val earned=known+eligible
            if(previous==null || earned!=known) prefs.edit().putStringSet("earned",earned.map{it.name}.toSet()).apply()
            val fresh=if(previous==null) emptyList() else (eligible-known).toList()
            book=MedalBook(earned,book.new+fresh)
        }
    }
    var showShelf by remember {mutableStateOf(false)}
    if(canShow && book.new.isNotEmpty()) {
        val first=book.new.first()
        LaunchedEffect(first) { delay(5800);book=book.copy(new=emptyList()) }
        Box(Modifier.zIndex(5f).fillMaxWidth().statusBarsPadding().padding(16.dp),contentAlignment=Alignment.TopCenter){
            Surface(onClick={showShelf=true;book=book.copy(new=emptyList())},shape=personalCard,color=CardPaper,shadowElevation=5.dp){
                Row(Modifier.padding(horizontal=16.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    MedalArt(first,76.dp,true)
                    Column { QuietText(if(book.new.size>1)"收到了 ${book.new.size} 枚小成就" else "收到了小成就")
                        Text(first.title,style=MaterialTheme.typography.titleMedium) }
                    JournalIcon(JournalIcons.Forward,"查看小成就",Modifier.size(18.dp))
                }
            }
        }
    }
    if(showShelf) CompositionLocalProvider(LocalMedals provides book) { MedalShelf { showShelf=false } }
    return book
}
