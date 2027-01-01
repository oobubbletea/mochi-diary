package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Thought

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.localdiary.android.data.Person
import androidx.room.withTransaction
import kotlinx.coroutines.launch

// A new preview can arrive while the old one is being encoded or checked.
// Capture a generation even for A -> loading -> A, where bitmap identity alone can match.
@Composable internal fun rememberPrintCheck(print:Bitmap?,fileName:String):PrintCheck {
    val host=androidx.activity.compose.LocalActivity.current
    val review=remember(print,fileName,print?.generationId){PrintCheck(print)}
    DisposableEffect(review){
        onDispose { if(host?.isChangingConfigurations!=true)review.invalidate() }
    }
    return review
}

@Composable internal fun PrintActions(print:Bitmap?, fileName:String, verify:(suspend ()->Boolean)?=null, onBusy:(Boolean)->Unit={}) {
    val ctx=LocalContext.current
    val app=ctx.applicationContext as DiaryApplication
    val export = LocalDocumentExport.current
    var sending by remember { mutableStateOf<Boolean?>(null) }
    val scope=rememberCoroutineScope()
    val checkPrint=rememberPrintCheck(print,fileName)
    val withPermission=rememberAlbumPermission()
    var choosing by remember(print){mutableStateOf(false)}
    fun notice(s:String)=android.widget.Toast.makeText(ctx,s,android.widget.Toast.LENGTH_SHORT).show()
    val ready=print!=null && sending==null && !export.busy
    fun send(share:Boolean, album:Boolean=false) {
        if (sending!=null || print==null || export.busy) return
        sending=share
        onBusy(true)
        scope.launch {
            suspend fun checkCurrent() {
                if(verify?.invoke()==false)throw CardChanged("照片或留言有变化，请重新预览")
                checkPrint()
            }
            try {
                checkCurrent()
                if(share) {
                    app.shareImage(print){intent->
                        checkCurrent()
                        ctx.startActivity(intent)
                    }
                } else if(album) {
                    app.saveInAlbum({checkCurrent()}) { write -> write(print) }
                    notice("已保存到相册")
                } else export.saveImage("$fileName.png",print,checkPrint)
            } catch(cancel:kotlinx.coroutines.CancellationException) { throw cancel }
              catch(changed:CardChanged){notice(changed.message ?: "请重新预览")}
              catch(_:Exception){notice(if(share)"分享失败，请重试" else "保存失败，请重试")}
              finally {sending=null;onBusy(false)}
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Box {
            RaisedIconAction({choosing=true},enabled=ready){
                if(sending==false || export.preparingPrint===checkPrint)CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp,color=DateAccent)
                else JournalIcon(JournalIcons.Download,"保存图片",Modifier.size(21.dp))
            }
            JournalActionMenu(choosing && ready,{choosing=false}) {
                JournalMenuOption("保存到相册",icon=JournalIcons.Photo) {
                    choosing=false
                    withPermission { send(false,album=true) }
                }
                JournalMenuOption("另存为文件",icon=JournalIcons.Download) {
                    choosing=false
                    send(false)
                }
            }
        }
        RaisedIconAction({send(true)},enabled=ready){
            if(sending==true)CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp,color=DateAccent)
            else JournalIcon(JournalIcons.Share,"分享图片",Modifier.size(20.dp))
        }
    }
}

internal enum class PairScene(val label:String) { Close("贴贴"),Toast("碰杯"),Meal("开饭"),Cake("生日") }

internal fun pairPrint(me:AvatarLook,friend:AvatarLook,scene:PairScene,sleeve:Thought?=null):Bitmap {
    val result=Bitmap.createBitmap(1440,1080,Bitmap.Config.ARGB_8888)
    val c=Canvas(result)
    c.scale(6f,6f)
    val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    fun tint(color:Long)=pen.apply{this.color=color.toInt()}
    val paper=when(scene) {
        PairScene.Close->0xfff7f2ef
        PairScene.Toast->0xffedf4f4
        PairScene.Cake->0xfffff4ea
        PairScene.Meal->0xfff7f3e8
    }
    val order=sleeve?.foodDetails
    c.drawColor(if(order==null)paper.toInt() else cupArt(TeaHouse.match(order.shopName),order.typeOfDrink).paper.toArgb())
    fun oval(x:Float,y:Float,rx:Float,ry:Float,col:Long)=c.drawOval(x-rx,y-ry,x+rx,y+ry,tint(col))
    fun rect(x:Float,y:Float,w:Float,h:Float,r:Float,col:Long)=c.drawRoundRect(x,y,x+w,y+h,r,r,tint(col))
    fun shape(col:Long,body:Path.()->Unit)=c.drawPath(Path().apply(body),tint(col))
    fun sparkle(x:Float,y:Float,r:Float) {
        c.save();c.translate(x,y);c.scale(r,r)
        shape(0xffe9b55c){moveTo(0f,-1f);quadTo(.22f,-.18f,1f,0f);quadTo(.15f,.22f,0f,1f);quadTo(-.18f,.2f,-1f,0f);quadTo(-.13f,-.16f,0f,-1f)}
        c.restore()
    }
    fun head(look:AvatarLook,x:Float,y:Float,angle:Float){
        c.save();c.translate(x,y);c.rotate(angle);c.translate(-50f,-52f)
        CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,androidx.compose.ui.graphics.Canvas(c),Size(100f,100f)){
            portraitHead(look,withPaws=false)
        }
        c.restore()
    }
    fun paw(look:AvatarLook,x:Float,y:Float,a:Float) {
        c.save();c.translate(x,y);c.rotate(a)
        val col=androidx.compose.ui.graphics.lerp(look.tint.color,Color(0xff675853),.29f).toArgb().toLong()
        shape(col){moveTo(-8f,0f);cubicTo(-8f,-8f,6f,-7f,8f,-1f);cubicTo(10f,7f,-8f,7f,-8f,0f)}
        c.restore()
    }
    val close=scene==PairScene.Close
    val apart=if(close) (if(me.shape==AvatarShape.TALL)39f else 45f)+(if(friend.shape==AvatarShape.TALL)39f else 45f)-4f else 105f
    val left=120f-apart/2
    val right=120f+apart/2
    val base=if(close)131f else 128f
    oval(120f,base,if(close)86f else 99f,7f,0x12665648)
    head(me,left,if(close)91f else 88f,if(close)9f else 4f)
    head(friend,right,if(close)93f else 89f,if(close)-10f else -4f)
    when(scene) {
        PairScene.Close-> {
            c.save();c.translate(119f,36f);c.rotate(-11f)
            shape(0xffd68988){moveTo(0f,10f);cubicTo(-24f,-4f,-7f,-16f,0f,-6f);cubicTo(9f,-15f,22f,-4f,0f,10f)}
            c.restore()
            sparkle(23f,69f,5f);sparkle(216f,109f,7f)
            paw(me,112f,115f,23f);paw(friend,125f,115f,-22f)
        }
        PairScene.Toast->{
            for(d in listOf(-1,1)){
                c.save();c.translate(120f+d*18.5f,124f);c.rotate(-d*14f)
                val tea=d<0
                rect(-13f,-16f,26f,35f,5f,if(tea)0xffd5a073 else 0xff76a3a0)
                if(tea) {
                    rect(-6f,-31f,3f,17f,1.5f,0xff91685a)
                    for(i in 0..3)oval(-8f+5.2f*i,12f-(i%2)*4f,2.3f,2.3f,0xff654737)
                } else {
                    rect(-7f,-4f,14f,14f,7f,0xfffffbf0)
                    oval(0f,3f,2.3f,4.5f,0xffa8754f)
                }
                rect(-15f,-19f,30f,6f,3f,if(tea)0xfff6d9aa else 0xff456e70)
                paw(if(tea)me else friend,d*13f,0f,d*26f)
                c.restore()
            }
            sparkle(120f,91f,7f);sparkle(127f,81f,3f)
        }
        PairScene.Cake->{
            oval(120f,145f,46f,5f,0xffe3c0b3)
            rect(86f,116f,68f,28f,6f,0xffe5ae79)
            rect(86f,129f,68f,5f,1f,0xffffe1bb)
            rect(85f,112f,70f,10f,5f,0xfffffbf1)
            repeat(7){oval(90f+it*10f,121f,5f,if(it%2==0)5f else 3f,0xfffffbf1)}
            for(i in listOf(-1,1))oval(120f+i*21,111f,6f,5.5f,0xffdc8179)
            rect(118f,97f,4f,16f,1.5f,0xff96b9b8)
            shape(0xffefa94c){moveTo(120f,95f);quadTo(111f,94f,121f,82f);quadTo(128f,94f,120f,95f)}
            paw(me,84f,121f,-20f);paw(friend,156f,121f,22f)
            sparkle(109f,43f,6f);sparkle(125f,34f,4f);sparkle(133f,49f,4f)
        }
        PairScene.Meal->{
            for(d in listOf(-1,1)){
                val x=120f+d*40f
                oval(x,120f,23f,11f,0xfffffcf6)
                repeat(6){oval(x-17f+it*7f,116f-(if(it in 2..3)4f else 0f),6f,6f,0xfffffcf6)}
                shape(if(d<0)0xff8aa8bc else 0xffcf9181){moveTo(x-25f,120f);quadTo(x-23f,144f,x,143f);quadTo(x+23f,144f,x+25f,120f)}
                paw(if(d<0)me else friend,x+d*23,123f,d*22f)
            }
            oval(120f,143f,25f,6f,0xffd5c9ad)
            repeat(6){oval(104f+6*it,140f-it%2*3f,5f,4.5f,if(it%2==0)0xffdba257 else 0xff99ae77)}
            sparkle(119f,95f,5f)
        }
    }
    if(sleeve!=null && order!=null){
        val title=order.shopName.ifBlank{order.drinkName}.ifBlank{"一起喝一杯"}
        pen.textAlign=Paint.Align.CENTER
        pen.textSize=10f
        pen.isFakeBoldText=true
        val label=android.text.TextUtils.ellipsize(title,android.text.TextPaint(pen),178f,android.text.TextUtils.TruncateAt.END)
        c.drawText(label.toString(),120f,23f,tint(0xff514b46))
        pen.isFakeBoldText=false
        pen.textSize=7f
        pen.letterSpacing=.08f
        val date=thoughtTime(sleeve).format(java.time.format.DateTimeFormatter.ofPattern("yyyy  /  MM  /  dd"))
        c.drawText(date,120f,166f,tint(0xff676561))
        for(i in 0..12)for(side in listOf(-1,1)){
            rect(120f+side*(45+4f*i),163f,2f,.7f,.35f,0x54726760)
        }
    }
    return result
}

internal fun drinkCompanions(entry:Thought,people:List<Person>) =
    people.filter { "food/"+entry.id in it.meetings }

@Composable internal fun CupSleeveAction(entry:Thought,companions:List<Person>){
    var choosing by rememberSaveable(entry.id){mutableStateOf(false)}
    var selected by rememberSaveable(entry.id){mutableStateOf<String?>(null)}
    TextButton({
        val only=companions.singleOrNull()
        if(only!=null)selected=only.id else choosing=true
    }){
        JournalIcon(JournalIcons.Cup,null,Modifier.size(19.dp))
        Spacer(Modifier.width(6.dp))
        Text("双人杯套")
    }
    if(!choosing && selected==null)return
    val people=rememberPeopleSnapshot()
    val db=LocalAnnualDatabase.current ?: (LocalContext.current.applicationContext as DiaryApplication).database
    val write=rememberSaveOperation()
    if(choosing) {
        val preferred=remember(companions){companions.map{it.id}.toSet()}
        PersonPicker(people?.sortedByDescending{it.id in preferred},"和谁碰杯",{choosing=false}) {
            write.clearError()
            selected=it.id
            choosing=false
        }
        return
    }
    val person=people?.find{it.id==selected} ?: companions.find{it.id==selected} ?: return
    val linked="food/"+entry.id in person.meetings
    val preferences=LocalContext.current.getSharedPreferences("portrait",android.content.Context.MODE_PRIVATE)
    var mine by rememberSaveable{mutableStateOf(preferences.getString("me",null) ?: AvatarLook().encode())}
    var changing by rememberSaveable{mutableStateOf(false)}
    val image=remember(mine,person.avatar,entry){
        pairPrint(AvatarLook.decode(mine),AvatarLook.decode(person.avatar),PairScene.Toast,entry)
    }
    PanelPage("双人杯套",{selected=null},enabled=!write.busy,actions={PrintActions(image,"双人杯套")}){
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=16.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
            Image(image.asImageBitmap(),"和"+person.name+"碰杯",Modifier.fillMaxWidth().aspectRatio(4f/3).clip(RoundedCornerShape(24.dp)))
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Text("和"+person.name+"一起",style=MaterialTheme.typography.titleMedium,
                    modifier=Modifier.weight(1f,fill=false),maxLines=1,overflow=TextOverflow.Ellipsis)
                if(linked) {
                    JournalIcon(JournalIcons.Check,null,Modifier.size(16.dp),tint=DateAccent)
                    Text("已记为同行",style=MaterialTheme.typography.labelLarge,color=DateAccent)
                } else TextButton({
                    write.run("未能关联，请重试"){
                        db.withTransaction {
                            val current=requireNotNull(db.thoughts().find(entry.id))
                            check(current.deletedAt==null && current.isFood && db.personal().person(person.id)!=null)
                            db.personal().link(person.id,"food/"+entry.id,"见面")
                        }
                    }
                },enabled=!write.busy,colors=ButtonDefaults.textButtonColors(containerColor=DateWash,contentColor=DateAccent)){
                    JournalIcon(JournalIcons.AddPerson,null,Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("记为同行")
                }
            }
            write.error?.let{QuietText(it)}
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                OutlinedButton({changing=true}){Text("捏捏我的团子")}
                OutlinedButton({choosing=true},enabled=!write.busy){Text("换个朋友")}
            }
            QuietText("图片只印店名或饮品名和日期，不印姓名。")
        }
        if(changing) AvatarStudio(mine,{changing=false},allowActions=false){
            preferences.edit().putString("me",it).apply()
            mine=it
            changing=false
        }
    }
}

@Composable internal fun PairStudio(person:Person,close:()->Unit) {
    val friend=remember(person.avatar){AvatarLook.decode(person.avatar)}
    var scene by rememberSaveable(person.id){mutableStateOf(PairScene.Close)}
    val preferences=LocalContext.current.getSharedPreferences("portrait",android.content.Context.MODE_PRIVATE)
    var mine by rememberSaveable{mutableStateOf(preferences.getString("me",null) ?: AvatarLook().encode())}
    var changing by rememberSaveable{mutableStateOf(false)}
    val image=remember(mine,friend,scene){pairPrint(AvatarLook.decode(mine),friend,scene)}
    PanelPage("团子合照",close,actions={PrintActions(image,"团子合照")}) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=16.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Image(image.asImageBitmap(),"我和"+person.name+"的合照",Modifier.fillMaxWidth().aspectRatio(4f/3).clip(RoundedCornerShape(24.dp)))
            JournalSegments(PairScene.entries,scene,{it.label}){scene=it}
            OutlinedButton({changing=true}) { JournalIcon(JournalIcons.Smile,null,Modifier.size(18.dp));Spacer(Modifier.width(7.dp));Text("捏捏合照里的我") }
        }
        if(changing) AvatarStudio(mine,{changing=false},allowActions=false){
            preferences.edit().putString("me",it).apply()
            mine=it
            changing=false
        }
    }
}
