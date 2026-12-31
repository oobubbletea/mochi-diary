package com.localdiary.android

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.format.DateTimeFormatter

internal data class CityMark(val name:String,val visits:List<MapRecord>){
    val first=visits.last().date
    val days=visits.distinctBy{it.date}.size
    val route=visits.asReversed().map{it.point}.distinctBy{it.lat to it.lon}.take(7)
}

internal suspend fun cityMarks(records:List<MapRecord>,places:PlaceNames):List<CityMark>{
    val known=mutableMapOf<Pair<Double,Double>,String?>()
    val grouped=linkedMapOf<String,MutableList<MapRecord>>()
    for(r in records.sortedWith(compareByDescending<MapRecord>{it.date}.thenByDescending{it.createdAt}.thenBy{it.key})){
        currentCoroutineContext().ensureActive()
        val key=r.point.lat to r.point.lon
        if(key !in known)known[key]=places.recordedCity(key.first,key.second)?.trim()?.takeIf{it.isNotBlank()}
        val label=known[key]?.removeSuffix("附近")?.trim()?.takeIf{it.isNotEmpty()} ?: continue
        val city=if(label.length>2)label.removeSuffix("市") else label
        grouped.getOrPut(city){mutableListOf()}.add(r)
    }
    return grouped.map { CityMark(it.key,it.value) }.sortedByDescending {it.first}
}

@Composable internal fun CityPassport(records:List<MapRecord>,close:()->Unit,open:(MapRecord)->Unit){
    val app=LocalContext.current.applicationContext as DiaryApplication
    val marks by produceState<List<CityMark>?>(null,records){
        value=withContext(Dispatchers.IO){cityMarks(records,app.placeNames)}
    }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val all=marks.orEmpty()
    val city=all.find{it.name==selected}
    var editing by rememberSaveable(selected){mutableStateOf(false)}
    val drawings=remember(app){app.cityArtPrefs()}
    var revision by remember { mutableIntStateOf(0) }
    val art=remember(revision,drawings){drawings.all}
    PanelPage(city?.name ?: "城市邮戳",{if(city==null)close() else selected=null}){
        if (all.isNotEmpty() && city == null) FeatureTip(Tip.City)
        when {
            marks==null -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){ CircularProgressIndicator() }
            all.isEmpty() -> JournalEmptyState("等一枚城市邮戳","给日记、碎碎念或吃喝加上地点，离线地图认出城市后就会盖章。",JournalIcons.Postmark)
            city==null -> {
                PanelSection("去过的城市","${all.size} 枚 · 按首次记录排列")
                LazyVerticalGrid(GridCells.Adaptive(144.dp),contentPadding=PaddingValues(vertical=14.dp),
                    horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(18.dp)){
                    items(all,key={it.name}){ mark ->
                        Column(Modifier.clip(personalCard).clickable{selected=mark.name},
                            horizontalAlignment=Alignment.CenterHorizontally){
                            CityStamp(mark,Modifier.fillMaxWidth().padding(5.dp),art[mark.name] as? String)
                            Text(mark.name,style=MaterialTheme.typography.titleMedium)
                            QuietText("${mark.days} 天 · ${mark.visits.size} 条")
                        }
                    }
                    if(all.sumOf{it.visits.size}<records.size)item(span={GridItemSpan(maxLineSpan)}){
                        QuietText("暂未识别城市的地点仍保留在地图里。")
                    }
                }
            }
            else -> LazyColumn(contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                item {
                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                        CityStamp(city,Modifier.widthIn(max=235.dp).fillMaxWidth().clip(personalCard)
                            .clickable(onClickLabel="编辑城市邮戳"){editing=true}.padding(12.dp),art[city.name] as? String)
                        TextButton({editing=true}){
                            JournalIcon(JournalIcons.Pencil,null,Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if(city.name in art)"更换邮戳图案" else "自定义邮戳")
                        }
                    }
                    PanelSection("城市足迹","首次记录 · ${city.first}")
                }
                items(city.visits,key={it.key}){row->
                    PanelCard {
                        PanelOption(row.title.ifBlank{row.kind.label},listOf(row.date.toString(),row.point.name)
                            .filter{it.isNotBlank()}.joinToString(" · "),row.kind.icon){open(row)}
                    }
                }
            }
        }
        if(editing && city!=null)CityStampEditor(city,art[city.name] as? String,{editing=false}){
            revision++
            editing=false
        }
    }
}

@Composable internal fun CityStamp(mark:CityMark,modifier:Modifier,art:String?=null){
    val custom by key(art) {
        produceState<android.graphics.Bitmap?>(null) {
            if(art!=null)value=withContext(Dispatchers.Default){runCatching{decodeStamp(art)}.getOrNull()}
        }
    }
    Canvas(modifier.aspectRatio(1.12f).rotate(if(mark.name.hashCode()%2==0)-2.4f else 2.2f)){
        val c=drawContext.canvas.nativeCanvas
        val count=c.save()
        c.scale(size.width/168f,size.height/150f)
        drawMark(c,mark,custom)
        c.restoreToCount(count)
    }
}

private fun drawMark(c:Canvas,mark:CityMark,custom:android.graphics.Bitmap?){
    val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    fun tint(col:Long)=p.apply{color=col.toInt();style=Paint.Style.FILL}
    fun dot(x:Float,y:Float,r:Float,col:Long)=c.drawCircle(x,y,r,tint(col))
    fun fill(col:Long,make:Path.()->Unit)=c.drawPath(Path().apply(make),tint(col))
    fun line(col:Long,w:Float,make:Path.()->Unit)=c.drawPath(Path().apply(make),tint(col).apply{style=Paint.Style.STROKE;strokeWidth=w})
    val milk=0xfffffcf4
    val dark=0xff514d49
    val tones=listOf(0xff6a908c,0xffae7973,0xff777e9c,0xff9a805d)
    val shade=when(mark.name){"深圳"->0;"铜陵"->1;else->Math.floorMod(mark.name.hashCode(),4)}
    val accent=tones[shade]
    val sky=listOf(0xffd9eeeb,0xfff7e1d6,0xffe5e7f4,0xfff4eace)[shade]
    c.drawRoundRect(4f,4f,164f,146f,4f,4f,tint(milk))
    for(i in 1..15)for(y in listOf(4f,146f))dot(4+10f*i,y,3f,0xffeeeff1)
    for(i in 1..13)for(x in listOf(4f,164f))dot(x,5+10f*i,3f,0xffeeeff1)
    c.drawRoundRect(13f,13f,155f,113f,4f,4f,tint(sky))
    if(custom!=null){
        val scale=minOf(142f/custom.width,100f/custom.height)
        val dx=custom.width*scale/2
        val dy=custom.height*scale/2
        val mask=Path().apply{addRoundRect(13f,13f,155f,113f,4f,4f,Path.Direction.CW)}
        c.save()
        c.clipPath(mask)
        p.isFilterBitmap=true
        c.drawBitmap(custom,null,android.graphics.RectF(84f-dx,63f-dy,84f+dx,63f+dy),p)
        c.restore()
    } else {
        dot(124f,38f,15f,0xffefb476)
        val cut=c.save()
        c.clipRect(13f,13f,155f,113f)
        when(mark.name){
            "深圳" -> {
                fill(0xff99c4be){moveTo(14f,94f);lineTo(14f,72f);lineTo(66f,74f);lineTo(77f,45f);quadTo(85f,51f,85f,76f);lineTo(132f,70f);lineTo(142f,50f);lineTo(150f,65f);lineTo(159f,98f)}
                fill(accent){moveTo(87f,95f);lineTo(95f,40f);lineTo(102f,21f);lineTo(110f,43f);lineTo(117f,94f)}
                line(milk,1.6f){moveTo(103f,36f);lineTo(108f,84f)}
                fill(0xff85adae){moveTo(113f,97f);quadTo(112f,71f,126f,55f);quadTo(130f,64f,133f,97f)}
            }
            "铜陵" -> {
                fill(0xffd5a691){moveTo(10f,85f);quadTo(65f,23f,116f,73f);quadTo(132f,49f,160f,65f);lineTo(160f,96f);lineTo(10f,96f)}
                for(x in listOf(77f,129f)){
                    for(i in -3..3)line(milk,1.6f){moveTo(x,44f);lineTo(x+i*8f,77f)}
                    line(accent,5f){moveTo(x,39f);lineTo(x,93f)}
                }
                line(accent,5f){moveTo(13f,77f);lineTo(160f,77f)}
            }
            else -> {
                val route=mark.route
                val west=route.minOf{it.lon}
                val north=route.maxOf{it.lat}
                val span=maxOf(route.maxOf{it.lon}-west,north-route.minOf{it.lat},.002)
                val points=route.map{ 78f+((it.lon-west)/span*56).toFloat() to 27f+((north-it.lat)/span*52).toFloat() }
                if(points.size==1){
                    line(accent,2f){moveTo(62f,54f);quadTo(90f,69f,116f,41f)}
                    fill(milk){moveTo(89f,36f);lineTo(134f,26f);lineTo(109f,54f);lineTo(105f,43f)}
                    fill(accent){moveTo(105f,43f);lineTo(134f,26f);lineTo(109f,49f)}
                } else {
                    line(accent,2f){points.forEachIndexed{i,(x,y)->if(i==0)moveTo(x,y) else lineTo(x,y)}}
                    for((x,y) in points){dot(x,y,4.5f,accent);dot(x,y,2f,milk)}
                }
            }
        }
        fill(accent){moveTo(10f,91f);cubicTo(57f,83f,98f,98f,160f,85f);lineTo(160f,120f);lineTo(10f,120f)}
        for(i in 0..2)line(0xafffffff,2f){moveTo(93f+i*18,99f+i%2*6);quadTo(99f+i*18,100f+i%2*6,105f+i*18,98f+i%2*6)}
        c.drawPath(mochiOutline(50f,85f,62f),tint(0xffd0cdca))
        for(x in listOf(39f,63f))line(dark,3f){moveTo(x-5,84f);quadTo(x,86f,x+5,84f)}
        line(dark,2f){moveTo(49f,90f);quadTo(51f,93f,54f,90f)}
        c.rotate(-13f,42f,59f)
        c.drawRoundRect(23f,55f,68f,61f,3f,3f,tint(accent))
        c.drawRoundRect(31f,44f,59f,58f,6f,6f,tint(accent))
        c.drawRoundRect(32f,51f,58f,55f,1f,1f,tint(milk))
        c.restoreToCount(cut)
    }
    p.textSize=11f;p.isFakeBoldText=true
    p.textSize*=minOf(1f,65f/p.measureText(mark.name))
    c.drawText(mark.name,15f,131f,tint(accent))
    p.textAlign=Paint.Align.RIGHT;p.textSize=9f;p.isFakeBoldText=false
    c.drawText(mark.first.format(DateTimeFormatter.ofPattern("yyyy.MM.dd")),152f,131f,tint(accent))
}
