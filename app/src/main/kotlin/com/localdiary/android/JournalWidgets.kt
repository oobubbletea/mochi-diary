package com.localdiary.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.room.InvalidationTracker
import com.localdiary.android.data.ThoughtDao
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*
import java.util.UUID

class WidgetWriter:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        bindDocumentExports()
        val app=application as DiaryApplication
        if(intent.action=="open-quote") {
            enableEdgeToEdge()
            setContent { WarmTheme {
                if (!app.draftsReady()) return@WarmTheme
                DiaryApp(app.database,app.photos,app.maps,quoteId=intent.getStringExtra("quote"))
            } }
            return
        }
        val kind=RecordKind.entries.firstOrNull {it.name==intent.action} ?: return finish()
        enableEdgeToEdge()
        setContent { WarmTheme {
            if (!app.draftsReady()) return@WarmTheme
            WidgetEntry(app, kind, ::finish) { entry ->
                DiaryApp(app.database, app.photos, app.maps, entry) { finish() }
            }
        } }
    }
}

@Composable internal fun WidgetEntry(app: DiaryApplication, kind: RecordKind, close: () -> Unit,
    content: @Composable (SharedEntry) -> Unit) {
    val clock = journalClock()
    fun writingDay(): Long = diaryAttributionDay(clock.now(), null,
        if (kind == RecordKind.Diary) app.diaryCutoff() else 0).toEpochDay()
    // Keep a chooser's original keys and day. Starting a new draft later is
    // a separate action, and must use the date at the time of that tap.
    val offeredDay = rememberSaveable(kind) { writingDay() }
    var day by rememberSaveable(kind) { mutableLongStateOf(offeredDay) }
    val options = remember(kind, offeredDay) {
        if (kind == RecordKind.Diary) app.drafts.diaryChoices(app.drafts.availableDiaryKeys(offeredDay))
        else app.drafts.unfinished(kind,LocalDate.ofEpochDay(offeredDay))
    }
    fun fresh() = if (kind == RecordKind.Diary) "new-diary/" + UUID.randomUUID() else freshMomentKey(kind)
    var chosen by rememberSaveable(kind) { mutableStateOf(if (options.isEmpty()) fresh() else null) }
    when {
        chosen != null -> content(if (kind == RecordKind.Diary) SharedEntry(kind, chosen, day)
            else SharedEntry(kind, null, day, chosen))
        kind == RecordKind.Diary -> DiaryDraftChoice(liveDraftChoices(options), close, {
            day = writingDay()
            chosen = fresh()
        }, offeredDay) { chosen = it }
        else -> MomentDraftChoice(kind, liveDraftChoices(options), close, LocalDate.ofEpochDay(offeredDay)) { key ->
            if (options.none { it.key == key }) day = writingDay()
            chosen = key
        }
    }
}

class QuickJournalWidget:JournalWidget()
class TodayJournalWidget:JournalWidget()
class MonthJournalWidget:JournalWidget()

private val widgetScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
private val widgetLock=Mutex()
private val kinds=listOf(QuickJournalWidget::class.java,TodayJournalWidget::class.java,MonthJournalWidget::class.java)

open class JournalWidget:AppWidgetProvider() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action in journalTimeActions || intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE ||
                intent.action == AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED) {
            val pending=goAsync()
            widgetScope.launch {
                try { (context.applicationContext as DiaryApplication).refreshWidgets(this@JournalWidget.javaClass) }
                finally {pending.finish()}
            }
        } else super.onReceive(context,intent)
    }
}

internal fun DiaryApplication.watchJournalWidgets(db:com.localdiary.android.data.DiaryDatabase) {
    db.invalidationTracker.addObserver(object:InvalidationTracker.Observer("diary_entries","thoughts","keepsakes") {
        override fun onInvalidated(tables:Set<String>) {
            widgetScope.launch {refreshWidgets()}
        }
    })
}

internal fun DiaryApplication.refreshWidgetStyle() { widgetScope.launch { refreshWidgets() } }

// A launcher can defer a date broadcast. Catch up once when the app next
// sees a new local date, time zone or illustration period.
internal data class WidgetPeriod(val date: LocalDate, val zone: ZoneId, val startHour: Int)
internal fun ZonedDateTime.widgetPeriod() = WidgetPeriod(toLocalDate(), zone, when (hour) {
    in 0..4 -> 0
    in 5..11 -> 5
    in 12..17 -> 12
    else -> 18
})
@Volatile private var refreshedPeriod: WidgetPeriod? = null
internal fun DiaryApplication.refreshWidgetsIfStale(now: ZonedDateTime) {
    if (refreshedPeriod != now.widgetPeriod()) widgetScope.launch { refreshWidgets(onlyIfStale = true) }
}

private suspend fun DiaryApplication.refreshWidgets(only:Class<*>?=null, onlyIfStale:Boolean=false) {
    try {
        widgetLock.withLock {
            val now = ZonedDateTime.now()
            val period = now.widgetPeriod()
            if (onlyIfStale && refreshedPeriod == period) return@withLock
            val manager=AppWidgetManager.getInstance(this)
            for((index,type) in kinds.withIndex()) {
                if(only!=null && type!=only)continue
                val ids=manager.getAppWidgetIds(ComponentName(this,type))
                if(ids.isEmpty())continue
                manager.updateAppWidget(ids,journalWidgetViews(index, now))
            }
            if (only == null) refreshedPeriod = period
        }
    } catch(e:CancellationException){throw e}
    catch(e:Exception) { android.util.Log.w("JournalWidget","Widget refresh failed",e) }
}

// Limit the indexed query first. A record's own zone determines its calendar day.
internal suspend fun ThoughtDao.widgetMonth(month: YearMonth) = betweenInstants(
    month.atDay(1).atStartOfDay(ZoneOffset.MAX).toInstant().toEpochMilli(),
    month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.MIN).toInstant().toEpochMilli()
).filter { YearMonth.from(thoughtTime(it)) == month }

internal suspend fun DiaryApplication.journalWidgetViews(index:Int, now:ZonedDateTime=ZonedDateTime.now()):RemoteViews {
    val today=now.toLocalDate()
    val month=YearMonth.from(today)
    val firstDay = month.atDay(1).toEpochDay()
    val endDay = month.plusMonths(1).atDay(1).toEpochDay()
    val rows = when(index) {
        1 -> database.diaries().betweenDays(today.toEpochDay(), today.toEpochDay()+1)
        2 -> database.diaries().betweenDays(firstDay, endDay)
        else -> emptyList()
    }
    val currentMoods = if(index == 1) resolveDiaryMoods(rows.flatMap { it.moods }) else emptyList()
    val quote=if(index==1)deskQuotes().quoteOn(today,database.diaries()) else null
    val image=when(index) {
        0->Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888)
        1->Bitmap.createBitmap(660,180,Bitmap.Config.ARGB_8888)
        else->Bitmap.createBitmap(672,644,Bitmap.Config.ARGB_8888)
    }
    val c=Canvas(image)
    val label=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xff202123.toInt();typeface=resources.getFont(R.font.oppo_sans_4)}
    if(index==2) {
        val moments=database.thoughts().widgetMonth(month)
        val days=calendarRecords(rows,moments.filterNot {it.isFood},moments.filter {it.isFood},now.zone)
        val first=month.atDay(1).dayOfWeek.value-1
        val lines=(first+month.lengthOfMonth()+6)/7
        val h=480f/lines
        val covers=database.keepsakes().coversBetween(firstDay, endDay).associateBy {it.epochDay}
        label.textSize=37f;label.isFakeBoldText=true
        c.drawText("${today.year}年${today.monthValue}月",48f,66f,label)
        label.textAlign=Paint.Align.CENTER;label.isFakeBoldText=false;label.textSize=24f;label.color=0xff71747a.toInt()
        "一二三四五六日".forEachIndexed { i,ch->c.drawText(ch.toString(),78+i*86f,117f,label)}
        for(n in 1..month.lengthOfMonth()) {
            val date=month.atDay(n)
            val list=days[date].orEmpty().filterNot {it is CalendarRecord.Later}
            val pos=first+n-1
            val x=78+(pos%7)*86f
            val y=140+(pos/7+.5f)*h
            val refs=list.flatMap {it.pictureRefs()}
            val cover=covers[date.toEpochDay()]?.photos?.firstOrNull()?.takeIf {list.isNotEmpty()}
            val photo=(listOfNotNull(cover)+refs).firstNotNullOfOrNull { photos.decode(it,132) }
            if(photo!=null) {
                val side=minOf(photo.width,photo.height)
                val dx=(photo.width-side)/2;val dy=(photo.height-side)/2
                val dest=RectF(x-36,y-36,x+36,y+36)
                c.save()
                c.clipPath(Path().apply {addRoundRect(dest,17f,17f,Path.Direction.CW)})
                c.drawBitmap(photo,Rect(dx,dy,dx+side,dy+side),dest,Paint(Paint.FILTER_BITMAP_FLAG))
                photo.recycle()
                c.drawColor(0x48000000)
                c.restore()
            }
            if(date==today) {
                label.color=0xff202123.toInt()
                if(photo==null)c.drawCircle(x,y,34f,label) else {
                    label.style=Paint.Style.STROKE;label.strokeWidth=4f
                    c.drawRoundRect(x-37,y-37,x+37,y+37,17f,17f,label)
                    label.style=Paint.Style.FILL
                }
            }
            label.color=if(photo!=null || date==today)Color.WHITE else 0xff202123.toInt()
            label.textSize=29f
            c.drawText(n.toString(),x,y+10,label)
            if(photo==null && list.isNotEmpty())c.drawCircle(x,y+22,3f,label)
        }
    } else {
        val sprite=when(now.widgetPeriod().startHour) {
            0 -> R.drawable.companion_idle
            5 -> R.drawable.companion_sleep
            12 -> R.drawable.companion_tea
            else -> R.drawable.companion_typing
        }
        // Each animation frame has different transparent margins. Centre the visible drawing.
        val art=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888)
        val frame=Canvas(art)
        if(now.hour<5) {
            val lamp=BitmapFactory.decodeResource(resources,R.drawable.companion_desk_lamp)
            frame.drawBitmap(lamp,null,RectF(8f,12f,184f,168f),label)
            lamp.recycle()
            paintSprite(frame,sprite,RectF(54f,53f,178f,164f))
        } else paintSprite(frame,sprite,RectF(8f,16f,184f,172f),if(now.hour in 5..11)18 else 0)
        val bounds=Rect()
        val pixels=IntArray(art.width*art.height)
        art.getPixels(pixels,0,art.width,0,0,art.width,art.height)
        pixels.forEachIndexed { i,pixel ->
            if(Color.alpha(pixel)>12) {
                val x=i%art.width
                val y=i/art.width
                bounds.union(x,y,x+1,y+1)
            }
        }
        if(!bounds.isEmpty) {
            val slot=if(index==0) RectF(30f,30f,162f,162f) else RectF(462f,6f,644f,174f)
            val fit=Matrix().apply { setRectToRect(RectF(bounds),slot,Matrix.ScaleToFit.CENTER) }
            c.drawBitmap(art,fit,Paint(Paint.FILTER_BITMAP_FLAG))
        }
        art.recycle()
        if(quote!=null)paintDeskQuote(c,quote.line)
        else if(index==1) {
            label.textSize=42f;label.isFakeBoldText=true
            c.drawText("${today.monthValue}月${today.dayOfMonth}日",16f,76f,label)
            val offset=label.measureText("${today.monthValue}月${today.dayOfMonth}日")
            label.textSize=28f;label.color=0xff686e75.toInt();label.isFakeBoldText=false
            c.drawText("星期"+"一二三四五六日"[today.dayOfWeek.value-1],36f+offset,74f,label)
            if(currentMoods.isEmpty()) c.drawText("今天过得怎么样？",16f,136f,label)
            currentMoods.take(6).forEachIndexed {i,m->paintMood(c,m,14+i*58,97,54)}
        }
    }
    return widgetLayout(index,image,quote?.id)
}

private fun Context.widgetAction(icon:ImageVector):Bitmap {
    val px=(22*resources.displayMetrics.density).toInt().coerceAtLeast(1)
    val bitmap=Bitmap.createBitmap(px,px,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap).apply { scale(px/24f,px/24f) }
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND }
    for(layer in JournalIcons.variant(icon,appearance).root) {
        if(layer !is VectorPath)continue
        val color=(layer.fill ?: layer.stroke) as? SolidColor ?:continue
        paint.style=if(layer.fill!=null) Paint.Style.FILL else Paint.Style.STROKE
        paint.color=color.value.toArgb()
        paint.strokeWidth=layer.strokeLineWidth
        canvas.drawPath(PathParser().addPathNodes(layer.pathData).toPath().asAndroidPath(),paint)
    }
    return bitmap
}

internal fun Context.widgetLayout(index:Int,image:Bitmap,quoteId:String?=null):RemoteViews {
    fun action(kind:RecordKind?):PendingIntent {
        val intent=if(kind==null) Intent(this,MainActivity::class.java) else Intent(this,WidgetWriter::class.java).setAction(kind.name)
        return PendingIntent.getActivity(this,kind?.ordinal?:20,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    return RemoteViews(packageName,R.layout.widget_journal).apply {
        val target=if(index==1)R.id.widget_today else R.id.journal_picture
        setImageViewBitmap(target,image)
        setContentDescription(target,if(quoteId!=null)"回到摘句原文" else listOf("写碎碎念","今日心情","照片月历")[index])
        val primary=if(quoteId==null) action(if(index==0)RecordKind.Thought else null) else
            PendingIntent.getActivity(this@widgetLayout,21,Intent(this@widgetLayout,WidgetWriter::class.java)
                .setAction("open-quote").putExtra("quote",quoteId),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        setOnClickPendingIntent(target,primary)
        if(index==1) {
            setViewVisibility(R.id.journal_picture,View.GONE)
            setViewVisibility(R.id.journal_tools,View.VISIBLE)
            setImageViewBitmap(R.id.widget_action_0,widgetAction(JournalIcons.Diary))
            setImageViewBitmap(R.id.widget_action_1,widgetAction(JournalIcons.Thoughts))
            setImageViewBitmap(R.id.widget_action_2,widgetAction(JournalIcons.Cup))
            setOnClickPendingIntent(R.id.widget_action_0,action(RecordKind.Diary))
            setOnClickPendingIntent(R.id.widget_action_1,action(RecordKind.Thought))
            setOnClickPendingIntent(R.id.widget_action_2,action(RecordKind.Food))
        }
    }
}
