package com.localdiary.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.saveable.rememberSaveable
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.FoodKind
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class StampGroup(val label:String) {
    Diary("日记"), Moment("碎碎念"), Chat("对话"), Food("吃喝"), Classic("经典")
}

internal enum class CardDesign(
    val group:StampGroup, val label:String, val tag:String?=null,
    @param:androidx.annotation.DrawableRes val image:Int?=null, val pose:Pose?=null, val work:WorkKind?=null
) {
    DiaryCalm(StampGroup.Diary, "平静", "calm", R.drawable.stamp_moods_calm),
    DiaryHappy(StampGroup.Diary, "开心", "happy", R.drawable.stamp_moods_happy),
    DiaryContent(StampGroup.Diary, "满足", "content", R.drawable.stamp_moods_content),
    DiaryHopeful(StampGroup.Diary, "期待", "hopeful", R.drawable.stamp_moods_hopeful),
    DiaryTired(StampGroup.Diary, "疲惫", "tired", R.drawable.stamp_moods_tired),
    DiaryIrritated(StampGroup.Diary, "烦躁", "irritated", R.drawable.stamp_moods_irritated),
    DiaryAnxious(StampGroup.Diary, "焦虑", "anxious", R.drawable.stamp_moods_anxious),
    DiaryLow(StampGroup.Diary, "低落", "low", R.drawable.stamp_moods_low),
    DiaryOrdinary(StampGroup.Diary, "日常", "ordinary", R.drawable.stamp_moods_ordinary),

    MomentHappy(StampGroup.Moment, "开心", "happy", R.drawable.stamp_moments_happy),
    MomentHopeful(StampGroup.Moment, "期待", "hopeful", R.drawable.stamp_moments_hopeful),
    MomentRelaxed(StampGroup.Moment, "放松", "relaxed", R.drawable.stamp_moments_relaxed),
    MomentIrritated(StampGroup.Moment, "烦躁", "irritated", R.drawable.stamp_moments_irritated),
    MomentHurt(StampGroup.Moment, "委屈", "hurt", R.drawable.stamp_moments_hurt),
    MomentTired(StampGroup.Moment, "好累", "tired", R.drawable.stamp_moments_tired),
    MomentOrdinary(StampGroup.Moment, "日常", "ordinary", R.drawable.stamp_moments_ordinary),

    ChatCalm(StampGroup.Chat, "平静", "calm", R.drawable.stamp_calls_calm),
    ChatHappy(StampGroup.Chat, "开心", "happy", R.drawable.stamp_calls_happy),
    ChatContent(StampGroup.Chat, "满足", "content", R.drawable.stamp_calls_content),
    ChatHopeful(StampGroup.Chat, "期待", "hopeful", R.drawable.stamp_calls_hopeful),
    ChatTired(StampGroup.Chat, "疲惫", "tired", R.drawable.stamp_calls_tired),
    ChatIrritated(StampGroup.Chat, "烦躁", "irritated", R.drawable.stamp_calls_irritated),
    ChatAnxious(StampGroup.Chat, "焦虑", "anxious", R.drawable.stamp_calls_anxious),
    ChatLow(StampGroup.Chat, "低落", "low", R.drawable.stamp_calls_low),
    ChatOrdinary(StampGroup.Chat, "日常", "ordinary", R.drawable.stamp_calls_ordinary),

    FoodMeal(StampGroup.Food, "吃饭", "meal", R.drawable.stamp_food_meal),
    FoodCoffee(StampGroup.Food, "咖啡", "coffee", R.drawable.stamp_food_coffee),
    FoodMilkTea(StampGroup.Food, "奶茶", "milktea", R.drawable.stamp_food_milktea),
    FoodOther(StampGroup.Food, "其他饮品", "other", R.drawable.stamp_food_other),

    Photo(StampGroup.Classic, "抱照片", pose=Pose.HugPhoto),
    Flip(StampGroup.Classic, "翻书", pose=Pose.Flip),
    Letter(StampGroup.Classic, "拆信", pose=Pose.Read),
    Phone(StampGroup.Classic, "聊天", pose=Pose.Typing),
    Stretch(StampGroup.Classic, "伸懒腰", pose=Pose.Stretch),
    Nap(StampGroup.Classic, "犯困", pose=Pose.Nap),
    Seal(StampGroup.Classic, "寄信", pose=Pose.Seal),
    NowReading(StampGroup.Classic,"在读",work=WorkKind.Book),
    NowWatching(StampGroup.Classic,"在看",work=WorkKind.Film),
    NowPlaying(StampGroup.Classic,"在听",work=WorkKind.Song)
}

internal data class CardStamp(val design:CardDesign, val weather:String?=null, val sheet:Int?=null, val scene:DayScene?=null) {
    fun draw(context:Context,canvas:Canvas,x:Float,y:Float,photo:Bitmap?) {
        design.work?.let { kind ->
            val mark=canvas.save()
            canvas.translate(x+10f,y)
            WorkPainter().draw(canvas,160f/250f,kind)
            canvas.restoreToCount(mark)
            return
        }
        design.image?.let { res ->
            val art = requireNotNull(androidx.core.content.ContextCompat.getDrawable(context,res)).mutate()
            art.setBounds(x.toInt(),y.toInt(),x.toInt()+180,y.toInt()+160)
            art.draw(canvas)
            return
        }
        val pose=requireNotNull(design.pose)
        if(scene!=null) {
            canvas.save()
            canvas.translate(x,y)
            canvas.scale(180f/320f,160f/284f)
            DayArtist(context,scene).paint(canvas,.5f)
            canvas.restore()
            return
        }
        if(sheet!=null) {
            context.paintSprite(canvas,sheet,RectF(x,y,x+180f,y+160f))
            return
        }
        val time=when(pose) {
            Pose.Nap -> 4.3f
            Pose.Read -> 3.1f
            Pose.Flip -> .91f
            Pose.Stretch -> 1.45f
            else -> 2.1f
        }
        val save=canvas.save()
        canvas.translate(x,y)
        MochiArtist().paint(canvas,180f,160f,pose,time,weather=weather,
            photo=photo.takeIf {pose==Pose.HugPhoto})
        if(pose==Pose.Typing && weather==null) {
            val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=0xffc6dfca.toInt()}
            canvas.drawRoundRect(4f,9f,71f,49f,17f,17f,ink)
            canvas.drawPath(Path().apply {
                moveTo(45f,46f);quadTo(49f,54f,60f,58f);lineTo(57f,44f);close()
            },ink)
            ink.color=0xff55725e.toInt()
            repeat(3){canvas.drawCircle(21f+16f*it,29f,4.3f,ink)}
        } else if(pose==Pose.Nap) {
            val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=0xff8699af.toInt()
                style=Paint.Style.STROKE
                strokeCap=Paint.Cap.ROUND
                strokeJoin=Paint.Join.ROUND
                strokeWidth=5f
            }
            canvas.drawPath(Path().apply {
                moveTo(122f,31f);lineTo(135f,29f);lineTo(124f,45f);lineTo(138f,43f)
                moveTo(143f,11f);lineTo(162f,8f);lineTo(146f,30f);lineTo(165f,27f)
            },ink)
        }
        canvas.restoreToCount(save)
    }
}

internal fun cardStamp(key:String,date:LocalDate?,photo:Boolean,chat:Boolean,mood:String?,
                       weather:String?=null,meal:FoodDetails?=null,work:WorkKind?=null):CardStamp {
    // A food share follows the recorded category, independent of ice, sugar or a photo.
    if(meal!=null) {
        val design=if(meal.recordedKind!=FoodKind.Drink) CardDesign.FoodMeal else when(meal.typeOfDrink) {
            DrinkType.Coffee -> CardDesign.FoodCoffee
            DrinkType.MilkTea -> CardDesign.FoodMilkTea
            DrinkType.Other -> CardDesign.FoodOther
        }
        return CardStamp(design)
    }
    if(!chat && work!=null && key.startsWith("thought/"))return CardStamp(CardDesign.entries.first{it.work==work})
    val group=when {
        chat -> StampGroup.Chat
        photo -> return CardStamp(CardDesign.Photo)
        key.startsWith("thought/") -> StampGroup.Moment
        else -> StampGroup.Diary
    }
    // Only visible moods may influence the automatic illustration.
    val designs=CardDesign.entries.filter { it.group==group }
    designs.firstOrNull { it.tag==mood }?.let { return CardStamp(it) }
    if(!chat) {
        if(date!=null) {
            val icon=calendarOccasions(date,1,emptyList())[date]?.firstOrNull()?.icon
            DayScene.forIcon(icon)?.let {return CardStamp(CardDesign.Phone,scene=it)}
            icon?.let(occasionSheets::get)?.let {return CardStamp(CardDesign.Phone,sheet=it)}
        }
        if(weather?.substringBefore('+') in setOf("rain","storm","thunder","rainbow","typhoon","snow") ||
            weather?.substringAfter('+') in setOf("melt","cold")) return CardStamp(CardDesign.Phone,weather)
    }
    return CardStamp(designs.first {it.tag=="ordinary"})
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardStampPicker(automatic:CardStamp,selected:CardDesign?,choose:(CardDesign?)->Unit) {
    val context=LocalContext.current
    val shape=RoundedCornerShape(18.dp)
    var group by rememberSaveable(automatic.design.group) {
        mutableStateOf(selected?.group ?: automatic.design.group)
    }
    val options=remember(group) { listOf(null) + CardDesign.entries.filter { it.group==group } }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement=Arrangement.SpaceBetween) {
            StampGroup.entries.forEach { tab ->
                val active=group==tab
                Text(tab.label,Modifier.clip(RoundedCornerShape(50))
                    .background(if(active) Paper else Color.Transparent)
                    .selectable(active,role=Role.Tab){group=tab}
                    .padding(horizontal=12.dp,vertical=10.dp),
                    style=MaterialTheme.typography.labelLarge,color=if(active) Ink else SecondaryInk)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap=6.dp
            val cellMin=64.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns=((maxWidth+gap)/(cellMin+gap)).toInt().coerceIn(1,5)
            val width=with(LocalDensity.current) {
                ((constraints.maxWidth-gap.roundToPx()*(columns-1))/columns).toDp()
            }
            FlowRow(Modifier.fillMaxWidth().selectableGroup(),maxItemsInEachRow=columns,
                horizontalArrangement=Arrangement.spacedBy(gap,Alignment.CenterHorizontally),
                verticalArrangement=Arrangement.spacedBy(gap)) {
                options.forEach { option ->
                    val stamp=option?.let { CardStamp(it) } ?: automatic
                    val label=option?.label ?: "自动"
                    val sample=key(stamp) {
                        produceState<Bitmap?>(null,context) {
                            value=withContext(Dispatchers.Default) {
                                Bitmap.createBitmap(180,160,Bitmap.Config.ARGB_8888).also {
                                    stamp.draw(context,Canvas(it),0f,0f,null)
                                }
                            }
                        }
                    }
                    val active=selected==option
                    Column(Modifier.width(width).clip(shape).background(if(active) Paper else Color.Transparent)
                        .border(1.dp,if(active) DateAccent else Color.Transparent,shape)
                        .selectable(active,role=Role.RadioButton){choose(option)}.padding(vertical=7.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.size(54.dp,48.dp)) {
                            sample.value?.let { Image(it.asImageBitmap(),null,Modifier.fillMaxSize()) }
                        }
                        Text(label,maxLines=1,style=MaterialTheme.typography.labelMedium,color=if(active) Ink else SecondaryInk)
                    }
                }
            }
        }
    }
}
