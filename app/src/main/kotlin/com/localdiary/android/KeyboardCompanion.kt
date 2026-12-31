package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import java.time.ZonedDateTime
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.DrinkTemperature

internal val keyboardCompanionWidth = 116.dp

internal val occasionSheets = mapOf(
    R.drawable.occasion_tree to R.drawable.companion_tree,
    R.drawable.occasion_chat_birthday to R.drawable.companion_chat,
    R.drawable.occasion_dawn to R.drawable.companion_dawn,
    R.drawable.occasion_crackers to R.drawable.companion_crackers,
    R.drawable.occasion_packet to R.drawable.companion_packet,
    R.drawable.occasion_tangyuan to R.drawable.companion_tangyuan,
    R.drawable.occasion_helmet to R.drawable.companion_helmet,
    R.drawable.occasion_zongzi to R.drawable.companion_zongzi,
    R.drawable.occasion_magpies to R.drawable.companion_magpies,
    R.drawable.occasion_moon to R.drawable.companion_moon,
    R.drawable.occasion_national to R.drawable.companion_national,
    R.drawable.occasion_pumpkin to R.drawable.companion_pumpkin,
    R.drawable.occasion_cake to R.drawable.companion_cake,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiaryKeyboardTools(date: LocalDate, rhythm: WritingRhythm, photoLookStart: Long, printRef:String?, weather:String?=null, guest:com.localdiary.android.data.Person?=null, hasPeople:Boolean, tools: @Composable (Dp) -> Unit) {
    val density = LocalDensity.current
    val contextForLook=androidx.compose.ui.platform.LocalContext.current
    val dailyOutfit=remember(contextForLook){contextForLook.readOutfit()}
    val keyboardOpen = WindowInsets.isImeVisible || WindowInsets.ime.getBottom(density) > 0
    var lampStart by rememberSaveable(date.toEpochDay()) { mutableLongStateOf(-1L) }
    val lookDuration = 8000L
    var looking by remember(photoLookStart) {
        mutableStateOf(photoLookStart > 0 && android.os.SystemClock.uptimeMillis() - photoLookStart < lookDuration)
    }
    LaunchedEffect(photoLookStart) {
        if (looking) {
            delay((photoLookStart + lookDuration - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L))
            looking = false
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        val edgeInset = 4.dp
        val target = minOf(keyboardCompanionWidth, maxHeight * .32f)
        val showCompanion = keyboardOpen || looking || guest!=null
        val endGap=if(showCompanion)8.dp else 0.dp
        // Count both pairs of 6dp insets and the fixed people button. Measure once,
        // so the companion doesn't shrink a frame after the keyboard opens.
        val fixed=24.dp + if(hasPeople)44.dp else 0.dp
        val available=maxWidth-fixed-endGap
        val button=((available - if(showCompanion)target+edgeInset else 0.dp)/5)
            .coerceIn(33.dp,44.dp).coerceAtMost((available/5).coerceAtLeast(0.dp))
        Box(Modifier.align(if(showCompanion)Alignment.BottomEnd else Alignment.BottomCenter)
            .padding(end=endGap)) { tools(button) }
        if (showCompanion) {
            val room = (available-button*5-edgeInset).coerceIn(0.dp, target)
            if (room > 0.dp) {
                val dao = annualDateDao()
                val personal by remember(dao) { dao.dates() }.collectAsState(initial = emptyList())
                val icon = remember(date, personal) {
                    calendarOccasions(date, 1, personal)[date]?.firstOrNull()?.icon
                }
                val cutoff=androidx.compose.ui.platform.LocalContext.current.diaryCutoff()
                var lateHour by remember { mutableStateOf(false) }
                val lamp by produceState(false, date) {
                    while (true) {
                        val now = ZonedDateTime.now()
                        lateHour=now.hour in 0..4
                        value = date == now.toLocalDate().minusDays(1) && date == diaryAttributionDay(now, null,cutoff)
                        delay(60_000L - now.second * 1000L - now.nano / 1_000_000L)
                    }
                }
                val spot=Modifier.align(Alignment.BottomStart).padding(start=edgeInset).width(room)
                var switching by remember {mutableStateOf(false)}
                LaunchedEffect(lamp) {
                    if(lamp && lampStart<0L) lampStart=android.os.SystemClock.uptimeMillis()
                    val left=lampStart+3600L-android.os.SystemClock.uptimeMillis()
                    if(lamp && left>0 && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                        switching=true
                        delay(left)
                    }
                    switching=false
                }
                val light=lampStart.takeIf{lamp && it>=0}
                val start=remember(rhythm){android.os.SystemClock.uptimeMillis()}
                LaunchedEffect(rhythm,start){rhythm.open(start)}
                val hug by produceState(false,photoLookStart,looking) {
                    value=false
                    if(looking && printRef!=null && kotlin.random.Random.nextInt(5)==0) {
                        delay(3600L)
                        value=true
                    }
                }
                when {
                    switching -> CompanionScene(R.drawable.companion_idle,spot,lampStart=light)
                    looking && hug && printRef!=null -> {
                        val app=androidx.compose.ui.platform.LocalContext.current.applicationContext as DiaryApplication
                        val print by produceState<android.graphics.Bitmap?>(null,printRef) {
                            value=app.photos.decode(printRef,150)
                        }
                        MotionCanvas(spot){ c,w,h,_,t ->
                            paint(c,w,h,Pose.HugPhoto,t,lamp,photo=print)
                        }
                    }
                    looking -> CompanionScene(R.drawable.companion_photo_look,spot,light,photoLookStart)
                    guest!=null -> GreetingGuest(guest,spot)
                    icon!=null -> OccasionCompanion(icon,spot,light)
                    else -> MotionCanvas(spot){ c,w,h,now,elapsed->
                        outfit=dailyOutfit
                        val state=rhythm.sample(now,lamp,lamp || lateHour)
                        paint(c,w,h,state.pose,state.time,lamp,typing=state.typing,weather=weather,elapsed=elapsed)
                    }
                }
            }
        }
    }
}

private val coldDrink=Regex("冰|冷萃|冷泡|冷饮|\\biced?\\b|cold\\s*brew",RegexOption.IGNORE_CASE)
private val withoutIce=Regex("去冰|无冰|不加冰|不要冰|no\\s*ice",RegexOption.IGNORE_CASE)
internal fun mealPose(kind: FoodKind?,shop:String,drink:String,category:String?,note:String,
                      temperature:DrinkTemperature?=null):Pose? = when(kind) {
    null -> null
    FoodKind.Meal -> Pose.Rice
    FoodKind.Drink -> when(drinkType(drink.ifBlank{shop},category)){
        DrinkType.Coffee -> when (temperature) {
            DrinkTemperature.Hot -> Pose.Hot
            DrinkTemperature.RoomTemp, DrinkTemperature.NoIce -> Pose.PlainCoffee
            DrinkTemperature.LessIce, DrinkTemperature.RegularIce -> Pose.Iced
            null -> when {
                withoutIce.containsMatchIn("$drink $note") || "常温" in "$drink $note" -> Pose.PlainCoffee
                coldDrink.containsMatchIn("$drink $note") -> Pose.Iced
                else -> Pose.Hot
            }
        }
        DrinkType.MilkTea -> Pose.Pearls
        DrinkType.Other -> Pose.Juice
    }
}

@Composable
internal fun FoodCompanion(kind: FoodKind?, shop: String, drink: String, modifier: Modifier, category:String?=null,
                          note:String="",familiar:Boolean=false, temperature:DrinkTemperature?=null) {
    val pose=remember(kind,shop,drink,category,note,temperature) {
        mealPose(kind,shop,drink,category,note,temperature)
    } ?: return
    var current by remember { mutableStateOf(pose) }
    val hold=remember {androidx.compose.animation.core.Animatable(1f)}
    val lean=remember {androidx.compose.animation.core.Animatable(0f)}
    var shownTemperature by remember {mutableStateOf(temperature)}
    LaunchedEffect(pose,temperature){
        if(pose!=current) {
            hold.animateTo(0f,androidx.compose.animation.core.tween(430))
            current=pose
        }
        shownTemperature=temperature
        hold.animateTo(1f,androidx.compose.animation.core.tween(560))
    }
    LaunchedEffect(familiar,shop) {
        if(familiar){
            delay(300)
            lean.animateTo(1f,androidx.compose.animation.core.tween(550))
            delay(910)
        }
        lean.animateTo(0f,androidx.compose.animation.core.tween(530))
    }
    key(current) {
        val surpriseCycle=remember { kotlin.random.Random.nextInt(10) }
        val animated=remember { android.animation.ValueAnimator.areAnimatorsEnabled() }
        MotionCanvas(modifier){ c,w,h,_,t->
            paint(c,w,h,current,t,lift=hold.value,lean=lean.value,temperature=shownTemperature,
                special=(t/6.6f).toInt()==surpriseCycle && animated)
        }
    }
}

// The calendar and the keyboard use the same scene for each occasion.
@Composable
internal fun OccasionCompanion(icon: Int, modifier: Modifier, lampStart: Long? = null) = key(icon) {
    val sheet = occasionSheets[icon]
    val scene = DayScene.forIcon(icon)
    when {
        sheet != null -> CompanionScene(sheet, modifier, lampStart)
        scene != null -> {
            val context = androidx.compose.ui.platform.LocalContext.current
            val artist = remember(context, scene) { DayArtist(context, scene) }
            OccasionCanvas(modifier, lampStart, artist::paint)
        }
        else -> AnniversaryCompanion(AnniversaryStyle.entries.first { it.icon == icon }, modifier, lampStart)
    }
}

@Composable
internal fun AnniversaryCompanion(style:AnniversaryStyle, modifier:Modifier, lampStart:Long?=null) = key(style) {
    if (style == AnniversaryStyle.Letter) {
        CompanionScene(R.drawable.companion_letter,modifier,lampStart)
    } else {
        val painter = remember { AnniversaryArtist() }
        OccasionCanvas(modifier,lampStart) { c,t -> painter.paint(c,style,t) }
    }
}

@Composable
internal fun OccasionCanvas(modifier:Modifier,lampStart:Long?,frame:(android.graphics.Canvas,Float)->Unit) {
        val lamp = if (lampStart!=null) ImageBitmap.imageResource(R.drawable.companion_desk_lamp) else null
        MotionCanvas(modifier) { c,w,h,_,seconds ->
            c.save()
            c.scale(w/320f,h/284f)
            if (lamp != null) {
                c.drawBitmap(lamp.asAndroidBitmap(),null,android.graphics.RectF(0f,0f,320f,284f),null)
                c.translate(84f,74f)
                c.scale(113f/160f,101f/142f)
            }
            frame(c,(seconds%3.6f)/3.6f)
            c.restore()
        }
}

@Composable
internal fun CompanionScene(id: Int, modifier: Modifier, lampStart: Long? = null, photoStart: Long? = null,
                           loopMillis: Long = 3000L) {
    val bitmap = ImageBitmap.imageResource(id)
    val frameCount = (bitmap.height / 142) * 6
    val light = if (lampStart != null) ImageBitmap.imageResource(R.drawable.companion_desk_lamp) else null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val motion = remember { android.animation.ValueAnimator.areAnimatorsEnabled() }
    val ignitionDuration = 3600L
    fun ignitionFrame(): Int = if (!motion || lampStart == null) 36 else
        ((android.os.SystemClock.uptimeMillis() - lampStart).coerceIn(0L, ignitionDuration) * 36 / ignitionDuration).toInt()
    var ignition by remember(lampStart) { mutableIntStateOf(ignitionFrame()) }
    val switchSheet = if (ignition < 36) ImageBitmap.imageResource(R.drawable.companion_lamp_switch) else null
    var frame by remember(id, photoStart) { mutableIntStateOf(0) }
    LaunchedEffect(id, photoStart, lampStart, lifecycle, loopMillis) {
        if (!motion) return@LaunchedEffect
        val start = photoStart ?: android.os.SystemClock.uptimeMillis()
        val period = when {
            photoStart != null -> 8000L
            id == R.drawable.companion_packet || id == R.drawable.companion_chat -> loopMillis*2
            else -> loopMillis
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val tick = (android.os.SystemClock.uptimeMillis() - start).coerceAtLeast(0)
                if (ignition < 36) ignition = ignitionFrame()
                frame = if (photoStart == null) ((tick % period) * frameCount / period).toInt()
                    else (tick * frameCount / period).toInt().coerceAtMost(frameCount - 1)
                if (photoStart != null && tick >= period && ignition == 36) break
                delay((period / frameCount).coerceAtLeast(1))
            }
        }
    }
    Canvas(modifier.aspectRatio(160f / 142f)) {
        val full = IntSize(size.width.toInt(), size.height.toInt())
        if (switchSheet != null) {
            drawImage(switchSheet, IntOffset(ignition % 6 * 160, ignition / 6 * 142), IntSize(160,142),
                IntOffset.Zero, full)
            return@Canvas
        }
        if (light != null) drawImage(light, dstSize = full)
        val offset = if (light == null) IntOffset.Zero else IntOffset(full.width * 42 / 160, full.height * 37 / 142)
        val dest = if (light == null) full else IntSize(full.width * 113 / 160, full.height * 101 / 142)
        drawImage(bitmap, IntOffset(frame % 6 * 160, frame / 6 * 142), IntSize(160,142), offset, dest)
    }
}
