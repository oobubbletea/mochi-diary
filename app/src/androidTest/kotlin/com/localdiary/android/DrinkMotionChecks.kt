package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import com.localdiary.android.data.*
import java.time.LocalDate
import java.util.UUID
import java.io.File

// Exercise the real editor and capture the visible result without selecting a pose in the test.
internal fun Instrumentation.verifyDrinkMotion(temperatures:Boolean=false, attachments:Boolean=false) {
    val app=targetContext.applicationContext as DiaryApplication
    val key="drink-motion-"+UUID.randomUUID()
    val sample=Thought(key,System.currentTimeMillis(),"Asia/Shanghai","",isFood=true,foodDetails=FoodDetails(FoodKind.Drink,"",""))
    val screen=startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun root(view:View):RootForTest? {
        if(view is RootForTest)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)root(view.getChildAt(i))?.let{return it}
        return null
    }
    fun action(label:String,text:String?=null) {
        var available=""
        repeat(15) {
            var done=false
            runOnMainSync {
                val owner=root(screen.window.decorView)?.semanticsOwner ?: return@runOnMainSync
                val nodes=owner.getAllSemanticsNodes(mergingEnabled=true)
                available=nodes.mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }.joinToString()
                for(node in nodes){
                    val config=node.config
                    val matches=config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true ||
                        config.getOrNull(SemanticsProperties.Text)?.any{ it.text==label }==true
                    if(!matches) continue
                    done=if(text==null) config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()==true
                        else config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(text))==true
                    if(done)break
                }
            }
            if(done){SystemClock.sleep(360);return}
            SystemClock.sleep(200)
        }
        error("Editor control unavailable: $label / $available")
    }
    fun shot(id:String){
        SystemClock.sleep(1980)
        val b=checkNotNull(uiAutomation.takeScreenshot())
        File(app.cacheDir,"order-$id.png").outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)}
        b.recycle()
    }
    var saved:FoodDetails?=null
    var revision=0
    fun show(row:Thought){
        val version=++revision
        runOnMainSync { screen.setContent { androidx.compose.runtime.key(version) { WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
                RecordEditor(key,false,row.text,row.photos,LocalDate.now(),app.photos,false,{},maps=app.maps,thought=row,
                    companions={PeopleControl(emptyList(),true,true,{false}){_,_->}},
                    onSave={_,_,_,_,_,food,_,_-> saved=food},onDelete=null)
            }
        } } } }
        SystemClock.sleep(700)
    }
    fun selected(temp:DrinkTemperature?) {
        var labels=listOf<String>()
        runOnMainSync {
            labels=root(screen.window.decorView)!!.semanticsOwner.getAllSemanticsNodes(true)
                .filter{ it.config.getOrNull(SemanticsProperties.Selected)==true }
                .flatMap{it.config.getOrNull(SemanticsProperties.Text).orEmpty()}.map{it.text}
                .filter{value->DrinkTemperature.entries.any{ it.label==value }}
        }
        check(labels==listOfNotNull(temp?.label)){"Expected $temp, selected $labels"}
    }
    try {
        show(sample)
        if(attachments) {
            fun bounds(label:String):androidx.compose.ui.geometry.Rect {
                var rect=androidx.compose.ui.geometry.Rect.Zero
                runOnMainSync {
                    val nodes=root(screen.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true).orEmpty()
                    rect=nodes.firstOrNull { node ->
                        val config=node.config
                        config.getOrNull(SemanticsProperties.TestTag)==label ||
                            config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true ||
                            config.getOrNull(SemanticsProperties.Text)?.any { it.text==label }==true
                    }?.boundsInWindow ?: androidx.compose.ui.geometry.Rect.Zero
                }
                return rect
            }
            fun checkInline(field:String) {
                // The final field can have multiple lines. Measure from its layout, not the first line of text.
                val before=bounds("order-fields")
                check(!bounds(field).isEmpty)
                val button=bounds(targetContext.getString(R.string.add_photo))
                check(!before.isEmpty && !button.isEmpty && button.top>=before.bottom-1f &&
                    button.top-before.bottom<targetContext.resources.displayMetrics.density*32f) { "$field $before / $button" }
            }
            shot("inline-drink")
            checkInline("下次怎么点（选填）")
            action("饮品名")
            shot("inline-focus")
            action("吃")
            shot("inline-meal")
            checkInline("备注（选填）")
            app.drafts.clear("moment/"+key)
            val refs=mutableListOf<String>()
            try {
                for(pose in listOf(Pose.Hot,Pose.Rice)) {
                    val image=Bitmap.createBitmap(360,if(pose==Pose.Hot)480 else 270,Bitmap.Config.ARGB_8888)
                    image.eraseColor(if(pose==Pose.Hot)0xffe2edea.toInt() else 0xfff8ebdb.toInt())
                    MochiArtist().paint(android.graphics.Canvas(image),360f,image.height.toFloat(),pose,1.35f)
                    val bytes=java.io.ByteArrayOutputStream()
                    image.compress(Bitmap.CompressFormat.PNG,100,bytes)
                    image.recycle()
                    refs+=app.photos.importOriginal(bytes.toByteArray().inputStream())
                }
                show(sample.copy(text="今天坐在了靠窗的位置。",photos=refs.toList(),
                    foodDetails=FoodDetails(FoodKind.Drink,"巷口咖啡","拿铁",nextOrder="下次试试燕麦奶",drinkTemperature=DrinkTemperature.LessIce)))
                shot("inline-photos")
                checkInline("下次怎么点（选填）")
                action(targetContext.getString(R.string.remove_photo))
                action("保存吃喝记录")
                check(saved?.drinkName=="拿铁")
            } finally {
                app.drafts.clear("moment/"+key)
                refs.forEach(app.photos::remove)
            }
            return
        }
        if(temperatures) {
            action("饮品名","拿铁")
            action("三分糖");action("热");selected(DrinkTemperature.Hot);shot("temp-hot")
            action("少冰");selected(DrinkTemperature.LessIce);shot("temp-less")
            check(app.drafts.read("moment/"+key)?.optString("drinkTemperature")=="LessIce")
            show(sample)
            selected(DrinkTemperature.LessIce)
            action("保存吃喝记录")
            val row=sample.copy(foodDetails=checkNotNull(saved))
            check(row.foodDetails.drinkTemperature==DrinkTemperature.LessIce && row.foodDetails.drinkSugar==DrinkSugar.Three)
            app.drafts.clear("moment/"+key)
            show(row)
            selected(DrinkTemperature.LessIce)
            action("少冰");selected(null)
            show(row);selected(null)
            action("常温");selected(DrinkTemperature.RoomTemp)
            action("去冰");selected(DrinkTemperature.NoIce)
            action("奶茶");action("饮品名","茉莉奶绿")
            action("正常冰");selected(DrinkTemperature.RegularIce);shot("temp-tea")
            action("其他")
            action("饮品名","")
            action("饮品名","晚风三号");shot("temp-citrus")
            action("饮品名","拿铁")
            action("保存吃喝记录")
            check(saved?.drinkCategory==DrinkType.Other.name)
            action("吃");shot("temp-meal");action("保存吃喝记录")
            check(saved?.foodKind==FoodKind.Meal && saved?.drinkTemperature==null && saved?.drinkSugar==null)
            app.drafts.clear("moment/"+key)
            show(row.copy(latitude=22.5,longitude=114.0,placeName="深圳市南山区深圳湾公园海风运动广场咖啡店"))
            shot("temp-long")
            return
        }
        action("饮品名","拿铁");shot("1-hot")
        action("备注（选填）","少冰");shot("2-ice")
        action("备注（选填）","去冰");shot("3-plain")
        action("备注（选填）","");action("饮品名","冰美式");shot("4-americano")
        action("奶茶");shot("5-override")
        action("吃");shot("6-rice")
    } finally {
        runOnMainSync { screen.finish() }
        app.drafts.clear("moment/"+key)
    }
}

internal fun Instrumentation.verifyTemperatureData()=runBlocking {
    val app=targetContext.applicationContext as DiaryApplication
    val file=File.createTempFile("temp-archive-",".zip",app.cacheDir)
    val name="temperature-"+UUID.randomUUID()+".db"
    val old=Thought("old",1234,"Asia/Shanghai","",true,FoodDetails(FoodKind.Drink,"店","拿铁"))
    val db = app.openDatabase(name)
    val dest=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    try {
        createHistoricalDatabase(app, name, 20) { sql ->
            sql.execSQL("INSERT INTO thoughts(id,createdAt,zoneId,text,isFood,foodKind,shopName,drinkName) VALUES('old',1234,'Asia/Shanghai','',1,'Drink','店','拿铁')")
            sql.execSQL("INSERT INTO annual_dates(id,name,month,day) VALUES('legacy','相识',2,29)")
        }
        check(db.personal().date("legacy")==com.localdiary.android.data.AnnualDate("legacy","相识",2,29))
        check(db.thoughts().find(old.id)==old)
        for(temp in DrinkTemperature.entries){
            val row=old.copy(id=temp.name,foodDetails=old.foodDetails.copy(drinkTemperature=temp))
            db.thoughts().save(row)
            check(row.revision(emptyList())!=old.revision(emptyList()))
            check(old.copy(id=row.id).canSupplement(row))
            check(!row.canSupplement(old.copy(id=row.id)))
            val expected=when(temp) {
                DrinkTemperature.Hot->Pose.Hot
                DrinkTemperature.RoomTemp, DrinkTemperature.NoIce->Pose.PlainCoffee
                else->Pose.Iced
            }
            check(mealPose(FoodKind.Drink,"","冰拿铁",null,"去冰",temp)==expected)
            check(mealPose(FoodKind.Drink,"","奶茶",null,"",temp)==Pose.Pearls)
        }
        file.outputStream().use {exportJournal(db,app.photos,it,draftSnapshot=emptyMap<String,String>())}
        readJournal(dest,app.photos,file,true)
        check(dest.thoughts().snapshot().toSet()==db.thoughts().snapshot().toSet())
        check(dest.thoughts().snapshot().size==6)
    } finally {
        db.close();dest.close();targetContext.deleteDatabase(name);file.delete()
    }
}
