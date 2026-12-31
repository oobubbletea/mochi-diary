package com.localdiary.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal enum class TopicArt(val key:String?, val label:String, val scene:Stationery) {
    Album(null,"相册",Stationery.Album), Joy("joy","开心",Stationery.Done),
    Grad("grad","毕业",Stationery.Wish), Work("work","工作",Stationery.Dusk),
    Melon("melon","吃瓜",Stationery.Health), Trip("trip","旅行",Stationery.Wish),
    Love("love","心动",Stationery.Post), Friends("friends","小聚",Stationery.Done),
    Meal("meal","干饭",Stationery.Done), Cat("cat","猫猫",Stationery.Post),
    Music("music","现场",Stationery.Album), Study("study","读书",Stationery.Health);
    companion object {
        fun of(key:String?)=entries.firstOrNull { it.key==key } ?: Album
    }
}

@Composable internal fun TopicArtPicker(value:String?, enabled:Boolean, change:(String?)->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus=LocalFocusManager.current
    val art=TopicArt.of(value)
    Row(Modifier.fillMaxWidth().clip(journalFieldShape).clickable(enabled=enabled){
        focus.clearFocus()
        open=true
    }.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
        TopicMark(art,Modifier.size(64.dp))
        Spacer(Modifier.width(12.dp))
        Text("专题图标",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
        QuietText(art.label)
        JournalIcon(JournalIcons.Forward,null,Modifier.padding(start=8.dp).size(16.dp),tint=SecondaryInk)
    }
    if(open) JournalFormSheet("专题图标",{open=false},{}) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns=if(maxWidth<264.dp)3 else 4
            CenteredOptions(TopicArt.entries.size,columns,Modifier.verticalScroll(rememberScrollState()),8.dp) { index->
                val option=TopicArt.entries[index]
                val current=option==art
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .then(if(current) Modifier.background(QuietSurface) else Modifier)
                    .selectable(current,role=Role.RadioButton){change(option.key);open=false}
                    .padding(vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    TopicMark(option,Modifier.size(60.dp))
                    Text(option.label,style=MaterialTheme.typography.labelMedium,color=if(current)Ink else SecondaryInk)
                }
            }
        }
    }
}

@Composable internal fun TopicMark(art:TopicArt, modifier:Modifier) {
    if(art==TopicArt.Album) {
        Box(modifier,contentAlignment=Alignment.Center) { MemoryCompanion(Pose.Album,Modifier.fillMaxWidth()) }
        return
    }
    Canvas(modifier.aspectRatio(1f)) {
        scale(size.width/100f, size.height/100f, Offset.Zero) { topicDrawing(art) }
    }
}

private fun DrawScope.topicDrawing(art:TopicArt) {
    val dark=Color(0xFF535867)
    val ink=Color(0xFF695E58)
    val gray=AvatarTint.MIST.color
    val gold=Color(0xFFF6BE5E)
    val cream=Color(0xFFFFF5DE)
    val pink=Color(0xFFE08988)
    val mint=Color(0xFF77A38F)
    val blue=Color(0xFF7294AF)
    fun dot(c:Color,x:Float,y:Float,r:Float)=drawCircle(c,r,Offset(x,y))
    fun line(c:Color,x:Float,y:Float,u:Float,v:Float,w:Float)=drawLine(c,Offset(x,y),Offset(u,v),w,StrokeCap.Round)
    fun rect(c:Color,x:Float,y:Float,w:Float,h:Float,r:Float)=drawRoundRect(c,Offset(x,y),Size(w,h),CornerRadius(r))
    fun path(c:Color,p:Path.()->Unit)=drawPath(Path().apply(p),c)
    fun star(x:Float,y:Float,r:Float)=path(gold) {
        moveTo(x,y-r);quadraticTo(x+r*.24f,y-r*.2f,x+r,y)
        quadraticTo(x+r*.24f,y+r*.2f,x,y+r);quadraticTo(x-r*.24f,y+r*.2f,x-r,y)
        quadraticTo(x-r*.24f,y-r*.2f,x,y-r)
    }
    fun head(face:AvatarFace,x:Float=50f,y:Float=51f,k:Float=.82f,tint:AvatarTint=AvatarTint.MIST) {
        withTransform({translate(x-50*k,y-52*k);scale(k,k,Offset.Zero)}) {
            portraitHead(AvatarLook(tint=tint,face=face))
        }
    }
    fun paws(x:Float,y:Float,space:Float){
        for(sign in listOf(-1,1))rotate(sign*24f,Offset(x+sign*space,y)) {
            drawOval(Color(0xFFAAA7A5),Offset(x+sign*space-6,y-4.6f),Size(12f,9.2f))
        }
    }
    when(art) {
        TopicArt.Album -> Unit
        TopicArt.Joy -> {
            head(AvatarFace.GRIN,y=55f,k=.9f)
            for(s in listOf(-1,1)) {
                line(gray,50+s*31f,68f,50+s*43f,46f,11f)
                star(50+s*37f,29f,if(s<0)10f else 7f)
                line(pink,50+s*19f,17f,50+s*22f,11f,4f)
            }
            star(45f,11f,6f)
        }
        TopicArt.Grad -> {
            head(AvatarFace.SMILING,y=56f)
            rotate(-9f,Offset(47f,24f)) {
                rect(dark,24f,16f,45f,18f,6f)
                path(Color(0xFF414659)){moveTo(8f,16f);lineTo(46f,4f);lineTo(85f,16f);lineTo(47f,27f);close()}
                line(gold,47f,15f,77f,19f,2.4f);line(gold,77f,19f,77f,34f,2.4f)
                line(gold,77f,32f,78f,40f,6f)
            }
            rotate(-16f,Offset(56f,77f)){
                rect(cream,32f,70f,48f,14f,6f);rect(pink,51f,70f,8f,14f,2f)
                paws(55f,79f,18f)
            }
        }
        TopicArt.Work -> {
            head(AvatarFace.SLEEPY,43f,47f,.81f)
            rotate(-5f,Offset(60f,78f)){
                rect(blue,38f,55f,52f,32f,5f);rect(dark,24f,83f,67f,5f,2f)
                dot(cream,64f,70f,4f)
            }
            rect(cream,7f,67f,18f,20f,5f);line(ink,9f,68f,23f,68f,3f)
            line(Color(0xFFB0B8BF),16f,61f,14f,56f,2.6f)
        }
        TopicArt.Melon -> {
            head(AvatarFace.CURIOUS,y=45f,k=.87f)
            rotate(-8f,Offset(50f,64f)) {
                drawArc(mint,0f,180f,true,Offset(14f,29f),Size(72f,64f))
                drawArc(cream,0f,180f,true,Offset(18f,34f),Size(64f,54f))
                drawArc(Color(0xFFEB8480),0f,180f,true,Offset(21f,38f),Size(58f,46f))
                for(i in -2..2)dot(ink,50f+i*9f,74f-i*i*1.65f,1.9f)
                paws(50f,67f,32f)
            }
            star(84f,21f,7f)
        }
        TopicArt.Trip -> {
            head(AvatarFace.WINK,y=53f)
            rotate(-14f,Offset(40f,24f)){
                rect(Color(0xFFDEAB68),20f,9f,40f,20f,9f)
                rect(mint,20f,21f,40f,6f,2f);rect(Color(0xFFF7D18B),6f,25f,70f,7f,4f)
            }
            rect(dark,30f,63f,40f,25f,5f);rect(dark,40f,59f,13f,6f,2f)
            dot(cream,50f,75f,9f);dot(blue,50f,75f,6f);dot(Color.White,53f,73f,2f)
            paws(50f,74f,21f);star(82f,51f,8f)
        }
        TopicArt.Love -> {
            head(AvatarFace.SHY,y=46f,k=.86f)
            path(pink){
                moveTo(50f,94f);cubicTo(5f,69f,36f,47f,50f,65f)
                cubicTo(66f,45f,95f,70f,50f,94f)
            }
            paws(50f,78f,19f);star(86f,24f,8f)
        }
        TopicArt.Friends -> {
            rotate(12f,Offset(32f,44f)){head(AvatarFace.SMILING,31f,44f,.64f,AvatarTint.OAT)}
            rotate(-12f,Offset(68f,48f)){head(AvatarFace.GRIN,69f,48f,.64f)}
            for(s in listOf(-1,1))rotate(22f*s,Offset(50+s*12f,67f)){
                rect(if(s<0)gold else mint,42+s*12f,61f,16f,23f,5f)
                line(cream,42+s*12f,61f,58+s*12f,61f,4f)
            }
            star(49f,14f,8f)
        }
        TopicArt.Meal -> {
            head(AvatarFace.PUFF,y=43f)
            line(ink,57f,69f,84f,41f,3f);line(ink,64f,70f,90f,47f,3f)
            for(i in -2..2)dot(cream,50f+10*i,62f+i*i*1.5f,9f)
            drawArc(blue,0f,180f,true,Offset(17f,41f),Size(66f,49f))
            line(blue,39f,90f,61f,90f,5f);paws(50f,70f,31f)
        }
        TopicArt.Cat -> {
            head(AvatarFace.SMILING,y=61f)
            val fur=Color(0xFFE4AF76)
            path(fur){moveTo(26f,28f);lineTo(28f,6f);lineTo(44f,17f);lineTo(58f,17f);lineTo(73f,6f);lineTo(75f,29f);close()}
            drawOval(fur,Offset(25f,12f),Size(51f,26f))
            for(x in listOf(40f,60f)){
                line(ink,x-3f,24f,x+2f,25f,2.4f);line(fur,x,35f,x-1f,42f,10f)
            }
            dot(ink,50f,28f,2f)
        }
        TopicArt.Music -> {
            head(AvatarFace.GRIN,y=52f)
            for(s in listOf(-1,1))rotate(16f*s,Offset(50f+s*34f,57f)){
                line(dark,50f+s*34f,63f,50f+s*34f,82f,6f)
                line(if(s<0)pink else blue,50f+s*34f,35f,50f+s*34f,63f,10f)
                dot(gray,50f+s*34f,72f,6f)
            }
            star(22f,19f,7f);star(76f,12f,9f)
        }
        TopicArt.Study -> {
            head(AvatarFace.FOCUSED,y=43f)
            for(s in listOf(-1,1)) {
                rotate(-s*10f,Offset(50f,69f)) {
                    val x=if(s<0)18f else 50f
                    rect(mint,x,62f,32f,31f,4f);rect(cream,x+2f,61f,28f,25f,3f)
                    line(gold,x+8f,68f,x+22f,68f,2f);line(gold,x+8f,74f,x+18f,74f,2f)
                }
            }
            paws(50f,74f,32f)
        }
    }
}
