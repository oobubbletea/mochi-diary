package com.localdiary.android

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Coordinates share the illustration's 420 x 900 central artboard.
internal data class YearFriend(
    val animal:String, val image:Int, val cover:Int, val paper:Color,
    val titleX:Int=210, val titleY:Int=195
)
internal val yearFriends=listOf(
    YearFriend("鼠",R.drawable.year_rat,R.drawable.front_rat, Color(0xffe2ebf1)),
    YearFriend("牛",R.drawable.year_ox,R.drawable.front_ox, Color(0xffe5eddf),266,179),
    YearFriend("虎",R.drawable.year_tiger,R.drawable.front_tiger, Color(0xfff8ebd6),210,164),
    YearFriend("兔",R.drawable.year_rabbit,R.drawable.front_rabbit, Color(0xfff3e4e6)),
    YearFriend("龙",R.drawable.year_dragon,R.drawable.front_dragon, Color(0xffe0edeb),153,167),
    YearFriend("蛇",R.drawable.year_snake,R.drawable.front_snake, Color(0xffe7eddf),210,158),
    YearFriend("马",R.drawable.year_horse,R.drawable.front_horse, Color(0xfff6e8df)),
    YearFriend("羊",R.drawable.year_sheep,R.drawable.front_sheep, Color(0xffe2ebec)),
    YearFriend("猴",R.drawable.year_monkey,R.drawable.front_monkey, Color(0xfff3e9d9),221,192),
    YearFriend("鸡",R.drawable.year_rooster,R.drawable.front_rooster, Color(0xffe9e7f2),165,155),
    YearFriend("狗",R.drawable.year_dog,R.drawable.front_dog, Color(0xfff6e6df),143,181),
    YearFriend("猪",R.drawable.year_pig,R.drawable.front_pig, Color(0xffebe8f3),210,162)
)
// One companion per calendar volume, even for entries before Lunar New Year.
internal fun yearFriend(year:Int)=yearFriends[Math.floorMod(year-2020,12)]

@Composable
internal fun YearFront(year:Int,onOpen:()->Unit) {
    val friend=yearFriend(year)
    val moonlit=friend.cover==R.drawable.front_sheep
    var opening by remember(year){mutableStateOf(false)}
    val slide=remember(year){Animatable(0f)}
    val open by rememberUpdatedState(onOpen)
    LaunchedEffect(opening) {
        if(opening) {
            slide.animateTo(1f,tween(250))
            open()
        }
    }
    Dialog(onDismissRequest={opening=true},properties=DialogProperties(
        usePlatformDefaultWidth=false,decorFitsSystemWindows=false,dismissOnClickOutside=false
    )) {
        val view=LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window,view).apply {
                    isAppearanceLightStatusBars=!moonlit
                    isAppearanceLightNavigationBars=true
                }
            }
        }
        Box(Modifier.fillMaxSize().graphicsLayer {
            translationY=-size.height*.15f*slide.value
            alpha=1f-slide.value
        }.background(friend.paper).pointerInput(year) {
            detectTapGestures { opening=true }
        }.pointerInput(year) {
            var travel=0f
            detectVerticalDragGestures(onDragStart={travel=0f},onDragEnd={
                if(travel < -40.dp.toPx())opening=true
            }) { change,amount -> change.consume(); travel+=amount }
        },contentAlignment=Alignment.Center) {
            YearIllustration(year) { opening=true }
        }
    }
}

@Composable
internal fun YearIllustration(year:Int,showTitle:Boolean=true,onOpen:(()->Unit)?=null) {
    val friend=yearFriend(year)
    val ink=if(friend.cover==R.drawable.front_sheep)Color(0xfffff7de) else Color(0xff394247)
    // Crop the sky's side bleed on phones. Keep the entire composition on tablets.
    BoxWithConstraints(Modifier.fillMaxSize().background(friend.paper).clipToBounds(),contentAlignment=Alignment.Center) {
        val h=minOf(maxHeight,maxWidth*2.44f)
        val unit=h/900
        val scale=LocalDensity.current.fontScale
        Box(Modifier.requiredSize(h*.6f,h),contentAlignment=Alignment.Center) {
            Image(painterResource(friend.cover),"团子和小"+friend.animal,Modifier.matchParentSize(),contentScale=ContentScale.FillBounds)
            if(showTitle) Column(Modifier.offset(x=unit*(friend.titleX-210),y=unit*(friend.titleY-450)),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Text(year.toString(),fontFamily=journalSerif,color=ink,fontSize=(unit.value*77/scale).sp,
                    lineHeight=(unit.value*98/scale).sp,letterSpacing=(unit.value*2/scale).sp)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(unit*14)) {
                    Spacer(Modifier.size(unit*33,1.dp).background(ink.copy(alpha=.44f)))
                    Text(friend.animal+"年手记",fontFamily=journalSerif,color=ink,
                        fontSize=(unit.value*18/scale).sp,letterSpacing=(unit.value*5/scale).sp,
                        lineHeight=(unit.value*28/scale).sp)
                    Spacer(Modifier.size(unit*33,1.dp).background(ink.copy(alpha=.44f)))
                }
            }
            if(onOpen!=null) Row(Modifier.offset(y=unit*348).background(Color.White.copy(alpha=.81f),CircleShape)
                .clickable(interactionSource=remember{MutableInteractionSource()},indication=null,onClick=onOpen)
                .padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Text("翻开手记",style=MaterialTheme.typography.labelLarge,color=Ink)
                Canvas(Modifier.size(12.dp)) {
                    val c=size.width/2f
                    val pen=1.55.dp.toPx()
                    drawLine(Color(0xff394247),Offset(c,c*1.9f),Offset(c,c*.12f),pen)
                    for(i in listOf(-1,1))drawLine(Color(0xff394247),Offset(c,c*.12f),Offset(c+i*c*.8f,c*.93f),pen)
                }
            }
        }
    }
}
