package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The same miniature landscape carries a keepsake from writing to reading. */
internal enum class Stationery(val figure:Int, val sky:Color, val hill:Color) {
    Wish(R.drawable.companion_letter,Color(0xFFE6F1F7),Color(0xFFB5D1C1)),
    Done(R.drawable.companion_letter,Color(0xFFFFEFDA),Color(0xFFB3D1BC)),
    Album(R.drawable.companion_photo_look,Color(0xFFEBECF9),Color(0xFFBFC5DE)),
    Post(R.drawable.companion_letter,Color(0xFFFFF0EB),Color(0xFFE9C7BD)),
    Dusk(R.drawable.companion_typing,Color(0xFFE8EBF8),Color(0xFFB0BED9)),
    Health(R.drawable.companion_idle,Color(0xFFE3F3F0),Color(0xFFACD1CB))
}

@Composable
internal fun PaperScene(scene:Stationery,caption:String,detail:String,modifier:Modifier=Modifier,
                        large:Boolean=false,action:Boolean=false,wrapCaption:Boolean=false,portrait:(@Composable ()->Unit)?=null) {
    val tall=large && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)==0
    val figure=if(tall) 104.dp else 72.dp
    Box(modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val w=size.width
            val h=size.height
            val u=minOf(h/100f,w/300f)
            drawRect(Brush.verticalGradient(listOf(scene.sky,scene.sky.copy(alpha=.37f))))
            val anchor=w-figure.toPx()*.65f
            fun point(x:Float,y:Float)=Offset(anchor+x*u,y*u)
            val evening=scene==Stationery.Dusk || scene==Stationery.Album
            drawCircle(if(evening)Color.White else Color(0xffffd595),u*12,point(-60f,25f))
            if(evening)drawCircle(scene.sky,11*u,point(-55f,21f))
            else {
                drawCircle(Color.White,6*u,point(-67f,34f))
                drawCircle(Color.White,4*u,point(-74f,36f))
                drawRoundRect(Color.White,point(-80f,35f),androidx.compose.ui.geometry.Size(26*u,5*u),androidx.compose.ui.geometry.CornerRadius(3*u))
            }
            fun hill(y:Float,end:Float,amplitude:Float,tint:Color) {
                drawPath(Path().apply {
                    moveTo(0f,h-y*u)
                    cubicTo(.38f*w,h-(y+amplitude)*u,.56f*w,h+(amplitude-8)*u,w,h-end*u)
                    lineTo(w,h);lineTo(0f,h);close()
                },tint)
            }
            hill(11f,39f,14f,scene.hill.copy(alpha=.46f))
            hill(5f,15f,-8f,scene.hill)
            fun star(x:Float,y:Float,r:Float) {
                val (a,b)=point(x,y)
                val s=r*u
                drawPath(Path().apply {
                    moveTo(a,b-s);quadraticTo(a,b,a+s*.8f,b);quadraticTo(a,b,a,b+s)
                    quadraticTo(a,b,a-s*.8f,b);quadraticTo(a,b,a,b-s)
                }, if(evening) Color.White else Color(0xFFF2B353))
            }
            star(33f,21f,6f);star(41f,13f,3f)
            if(scene==Stationery.Post) {
                val route=Path().apply {
                    moveTo(0f,h-9*u)
                    cubicTo(w*.15f,h-4*u,w*.45f,h-8*u,anchor-62*u,h-32*u)
                }
                drawPath(route,Color(0xFFBE867D),style=androidx.compose.ui.graphics.drawscope.Stroke(
                    width=1.3f*u,cap=StrokeCap.Round,pathEffect=PathEffect.dashPathEffect(floatArrayOf(3*u,5*u))))
            }
            if(portrait==null && (scene==Stationery.Done || scene==Stationery.Wish)) {
                fun flower(x:Float,y:Float,r:Float) {
                    val center=Offset(w+x*u,h+y*u)
                    repeat(5) {rotate(it*72f+13f,center) {
                        drawCircle(Color.White,2.2f*r*u,center-Offset(0f,3f*r*u))
                    }}
                    drawCircle(Color(0xfff1b558),1.9f*r*u,center)
                }
                flower(-109f,-10f,.92f);flower(-120f,-7f,.58f)
                if(scene==Stationery.Done) {
                    flower(-134f,-12f,1.15f);flower(-150f,-8f,.74f);flower(-164f,-9f,.58f)
                    star(-12f,13f,5f);star(8f,19f,4f)
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min=if(tall)116.dp else 82.dp)
            .padding(start=if(scene==Stationery.Health)16.dp else 20.dp,end=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end=14.dp,top=8.dp,bottom=14.dp),
                verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text(caption,style=if(tall)MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                    maxLines=if(wrapCaption) Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis,color=Ink)
                if(detail.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(detail,Modifier.weight(1f,fill=false),color=SecondaryInk,style=MaterialTheme.typography.bodySmall,
                        maxLines=if(scene==Stationery.Health)4 else 2,overflow=TextOverflow.Ellipsis)
                    if(action)JournalIcon(JournalIcons.Chevron,null,Modifier.size(15.dp),tint=SecondaryInk)
                }
            }
            if(portrait!=null)portrait()
            else when(scene){
                Stationery.Post -> MemoryCompanion(Pose.Seal,Modifier.width(figure))
                Stationery.Done -> MemoryCompanion(Pose.Check,Modifier.width(figure))
                Stationery.Album -> MemoryCompanion(Pose.Album,Modifier.width(figure))
                else -> CompanionScene(scene.figure,Modifier.width(figure),loopMillis=4400)
            }
        }
    }
}

@Composable internal fun Letterhead(scene:Stationery,title:String,note:String,seal:Int?=null) {
    if(WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)!=0) return
    val portrait: (@Composable () -> Unit)? = if(seal==null) null else {
        { MemoryCompanion(Pose.Seal,Modifier.width(72.dp),seal=seal) }
    }
    PaperScene(scene,title,note,Modifier.clip(personalCard),portrait=portrait)
}

@Composable internal fun LittleConversation() {
    Box(Modifier.size(width=116.dp,height=82.dp)) {
        MochiAvatar(AvatarLook(AvatarTint.BLUE,AvatarFace.SMILING),
            Modifier.align(Alignment.BottomStart).size(66.dp).graphicsLayer {rotationZ=8f},backdrop=false)
        MochiAvatar(AvatarLook(AvatarTint.OAT,AvatarFace.SLEEPY),
            Modifier.align(Alignment.BottomEnd).size(61.dp).graphicsLayer {rotationZ=-7f},backdrop=false)
        Canvas(Modifier.align(Alignment.TopCenter).size(38.dp,25.dp)) {
            val w=size.width
            val h=size.height
            val green=Color(0xFFB6D6C8)
            rotate(-7f) {
                drawOval(green,size=androidx.compose.ui.geometry.Size(w,h*.84f))
                drawPath(Path().apply {
                    moveTo(w*.29f,h*.64f);quadraticTo(w*.3f,h*.86f,w*.18f,h)
                    quadraticTo(w*.45f,h*.94f,w*.51f,h*.69f)
                },green)
                repeat(3){drawCircle(Color.White,w*.054f,Offset(w*(.3f+it*.2f),h*.43f))}
            }
        }
    }
}
