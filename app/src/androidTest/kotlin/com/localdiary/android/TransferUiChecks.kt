package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.runBlocking
import java.io.*
import java.time.*
import java.util.UUID

internal fun Instrumentation.verifyTransferUi(onlyGaps:Boolean=false, onlyDraftAlbum:Boolean=false,
        onlyDrag:Boolean=false, onlyEdges:Boolean=false, onlyPreview:Boolean=false, onlyMixed:Boolean=false,
        onlyRefresh:Boolean=false, onlyFilePreview:Boolean=false){
    val app=targetContext.applicationContext as DiaryApplication
    val db=Room.inMemoryDatabaseBuilder(app,DiaryDatabase::class.java).build()
    val screen=startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val folder=File(app.cacheDir,"story-cards").apply{mkdirs()}
    val token=UUID.randomUUID().toString()
    val temps=mutableListOf<File>()
    fun temp(ext:String)=File(folder,"transfer-$token-${temps.size}.$ext").also{temps.add(it)}
    fun url(f:File)=FileProvider.getUriForFile(app,app.packageName+".cards",f)
    fun find(n:Node?,label:String,exact:Boolean=false):Node?{
        if(n==null)return null
        fun matches(text:CharSequence?)=if(exact)text?.toString()==label else text?.contains(label)==true
        if(matches(n.text) || matches(n.contentDescription))return n
        for(i in 0 until n.childCount)find(n.getChild(i),label,exact)?.let{return it}
        return null
    }
    fun waitForControl(label:String,exact:Boolean):Node{
        repeat(70){
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label,exact)?.let{return it}
            SystemClock.sleep(110)
        }
        error("Missing control $label")
    }
    fun await(label:String)=waitForControl(label,false)
    fun tap(label:String){
        var n=waitForControl(label, label in setOf("预览","选择当前项","取消选择当前项"))
        while(!n.isClickable)n=n.parent?:error("Not clickable $label")
        check(n.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(240)
    }
    fun shot(id:String){
        SystemClock.sleep(640)
        val b=uiAutomation.takeScreenshot()!!
        File(app.cacheDir,"transfer-$id.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        b.recycle()
    }
    fun show(body:@Composable ()->Unit) {
        runOnMainSync { screen.setContent { WarmTheme {Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){body()}} } }
        SystemClock.sleep(500)
    }
    var other:android.app.Activity?=null
    try {
        if (onlyGaps) {
            var exported = 0
            var visited = 0
            var asking by mutableStateOf(false)
            show {
                BackupPanel(BackupEstimate(240_000,2,"approval",1), "尚未导出完整备份", "10 条记录",
                    null,false,reviewDrafts={visited++}) { asking = true }
                if (asking) MissingDraftSheet(2, { asking=false },1) { exported++ }
            }
            await("1 份草稿、2 个草稿附件")
            check(uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("导出完整备份")
                .none { it.text?.toString()=="导出完整备份" })
            tap("查看草稿")
            runOnMainSync { check(visited==1) }
            tap("导出可用内容"); await("部分草稿无法读取")
            await("本机保留原件"); shot("gaps"); tap("取消")
            runOnMainSync { check(!asking && exported==0) }
            show {
                PanelPage("恢复预览",{}) {
                    RestorePreviewContent(ArchiveCount(0,1,0,0,drafts=2),emptyMap(),false,"",
                        Modifier.weight(1f),missing=2,unreadable=1){_,_->}
                }
            }
            await("这份备份未包含 1 份草稿、2 个草稿附件")
            shot("gaps-preview")
            return
        }
        val day=LocalDate.of(2026,11,22)
        val images=listOf(Pose.Read,Pose.Hot,Pose.Rice,Pose.Iced).mapIndexed { i,pose->
            val b=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888)
            b.eraseColor(listOf(0xffeaeef4,0xfffaf1e5,0xffedf3ea,0xfff7e6ef)[i].toInt())
            MochiArtist().paint(Canvas(b),400f,400f,pose,1.2f)
            val f=temp("png")
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
            b.recycle()
            AlbumImage(url(f).toString(),"样图$i",if(i==3)day.plusDays(1)else day)
        }
        check(!defaultPhotoDay(day.minusDays(1),images))
        check(!defaultPhotoDay(null,images))
        if (onlyFilePreview) {
            val document=images.first().uri
            val registry=object:androidx.activity.result.ActivityResultRegistryOwner {
                override val activityResultRegistry=object:androidx.activity.result.ActivityResultRegistry(){
                    override fun <I,O> onLaunch(requestCode:Int, contract:androidx.activity.result.contract.ActivityResultContract<I,O>,
                        input:I,options:androidx.core.app.ActivityOptionsCompat?){
                        check(contract is androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments)
                        check((input as Array<*>).toList()==listOf("image/*","video/*"))
                        dispatchResult(requestCode,android.app.Activity.RESULT_OK,Intent().setData(android.net.Uri.parse(document)))
                    }
                }
            }
            val picked=java.util.concurrent.atomic.AtomicReference<List<String>>()
            var mounted by mutableStateOf(true)
            show {
                val state=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                CompositionLocalProvider(androidx.activity.compose.LocalActivityResultRegistryOwner provides registry){
                    if(mounted) state.SaveableStateProvider("picker") {
                        AlbumSheet(app.photos,emptyList(),false,false,0,day,{},{},picked::set,
                            loadAlbums={ error("No album access") },includeVideos=true)
                    } else androidx.compose.material3.Text("已暂存选择")
                }
            }
            try {
                tap("从文件选择")
                tap("预览")
                tap("取消选择当前项")
                waitForControl("选择当前项",true)
                runOnMainSync { mounted=false }
                await("已暂存选择")
                runOnMainSync { mounted=true }
                tap("选择当前项")
                await("已选 1 项")
                tap("添加（1）")
                check(picked.get()==listOf(document))
            } finally { app.photos.releasePickerAccess(document) }
            return
        }
        if (onlyRefresh) {
            var revision by mutableIntStateOf(0)
            val picked=java.util.concurrent.atomic.AtomicReference<List<String>>()
            show {
                val version=revision
                AlbumSheet(app.photos,emptyList(),true,false,version,day,{},{},picked::set,
                    {DeviceAlbums(images.drop(version),emptyList())},includeVideos=true)
            }
            tap("样图0");tap("样图1");await("添加（2）")
            tap("放大预览样图0")
            await("取消选择当前项")
            runOnMainSync { revision=1 }
            await("此项已无法访问")
            check(find(uiAutomation.rootInActiveWindow,"选择当前项")==null)
            await("已选 1 项")
            tap("关闭")
            await("有 1 项已无法访问")
            tap("预览")
            tap("取消选择当前项")
            tap("选择当前项")
            tap("添加（1）")
            check(picked.get()==listOf(images[1].uri))
            return
        }
        if (onlyMixed) {
            check(app.packageName.endsWith(".daycheck"))
            val movie=temp("mp4")
            renderCanvasMovie(movie,320,240,10,25) { c, i -> c.drawColor(0xff6789aa.toInt()+i) }
            val clip=AlbumImage(url(movie).toString(),"短片",day,videoDuration=2500L)
            val all=listOf(images[0],clip,images[1])
            var picked=listOf<String>()
            show { AlbumSheet(app.photos,emptyList(),true,false,0,day,{},{},{picked=it},
                {DeviceAlbums(all,emptyList())},onCropped={error("No cropping")},includeVideos=true) }
            await("最近项目");await("0:02")
            val videoTile=Rect().also { await("短片").getBoundsInScreen(it) }
            fun hasFrame():Boolean {
                val screenShot=checkNotNull(uiAutomation.takeScreenshot())
                val color=screenShot.getPixel(videoTile.centerX(),videoTile.centerY())
                screenShot.recycle()
                return android.graphics.Color.blue(color) - android.graphics.Color.red(color) > 30
            }
            check((1..20).any { SystemClock.sleep(180);hasFrame() }) { "Missing video thumbnail" }
            shot("mixed")
            tap("放大预览样图0");await("1 / 3");tap("选择当前项");shot("checked");await("取消选择当前项")
            val bounds=Rect().also { await("照片").getBoundsInScreen(it) }
            fun next() {
                val start=SystemClock.uptimeMillis()
                for (i in 0..15) {
                    val action=when(i){0->MotionEvent.ACTION_DOWN;15->MotionEvent.ACTION_UP;else->MotionEvent.ACTION_MOVE}
                    val e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,
                        bounds.left+bounds.width()*(.85f-i*.046f),bounds.exactCenterY(),0)
                    e.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                    uiAutomation.injectInputEvent(e,true)
                    e.recycle()
                    SystemClock.sleep(18)
                }
                SystemClock.sleep(500)
            }
            next();await("2 / 3");await("播放");tap("选择当前项");shot("video")
            tap("播放");await("暂停");next();await("3 / 3");tap("选择当前项")
            tap("取消选择当前项");await("已选 2 项");tap("选择当前项")
            await("已选 3 项");shot("preview-add")
            tap("添加（3）")
            check(picked==all.map{it.uri})
            val draftKey="new-diary/$token"
            val batch=EditorPhotoBatch(picked,PhotoDestination.Tray,false,before="")
            val refs=runBlocking{app.photos.stageEditorBatch(batch)}
            try {
                check(inspectMedia(app.photos.readableFile(refs[1]))?.kind==MediaKind.Video)
                val before="拆开一封去年的信。"
                val body=before+"原来那天我也在等下雪。"
                app.drafts.write(draftKey,day.toEpochDay(),body,emptyList(),emptyList(),null,tray=refs,
                    position=intArrayOf(0,before.length,0))
                show { RecordEditor(draftKey,true,"",emptyList(),day,app.photos,false,{},
                    onSave={_,_,_,_,_,_,_,_->},onDelete=null) }
                fun hold(label:String) {
                    var node=waitForControl(label,true)
                    while(!node.isLongClickable) node=node.parent?:error("Cannot hold $label")
                    check(node.performAction(Node.ACTION_LONG_CLICK))
                    SystemClock.sleep(360)
                }
                await("托盘视频 2");shot("mixed-tray")
                hold("托盘照片 1")
                await("1 / 3");await("插入光标处");await("照片");shot("tray-preview")
                tap("关闭");await("托盘照片 1")
                check(app.drafts.read(draftKey)?.attachedPhotos()==emptyList<String>())
                tap("托盘照片 1");await("托盘照片 1，已插入")
                hold("托盘照片 1，已插入");await("定位到正文");await("照片");shot("tray-placed")
                next();await("2 / 3");await("插入光标处")
                SystemClock.sleep(650);await("播放")
                tap("插入光标处");await("托盘视频 2，已插入")
                check(app.drafts.read(draftKey)?.attachedPhotos()==refs.take(2))
                check(app.drafts.read(draftKey)?.photoOffsets()==listOf(before.length,before.length))
                hold("托盘视频 2，已插入");await("2 / 3");tap("定位到正文")
                await("托盘视频 2，已插入")
                check(app.drafts.read(draftKey)?.attachedPhotos()==refs.take(2))
                tap("全部插入");await("托盘视频 2，已插入");shot("mixed-insert")
                val saved=checkNotNull(app.drafts.read(draftKey))
                check(saved.attachedPhotos()==refs && saved.trayPhotos()==refs)
                check(saved.getString("body")==body)
                hold("托盘照片 1，已插入");await("定位到正文");next();await("2 / 3")
                tap("移出托盘");await("托盘照片 2，已插入")
                val afterRemoval=checkNotNull(app.drafts.read(draftKey))
                check(afterRemoval.attachedPhotos()==refs && afterRemoval.trayPhotos()==refs-refs[1])
                tap("撤销");await("托盘视频 2，已插入")
                check(app.drafts.read(draftKey)?.trayPhotos()==refs)
                // A missing unplaced file cannot silently turn into a video in the body.
                show { Spacer(Modifier.size(1.dp)) }
                val missing="draft:"+UUID.randomUUID()
                app.drafts.write(draftKey,day.toEpochDay(),body,emptyList(),emptyList(),null,tray=listOf(missing))
                show { RecordEditor(draftKey,true,"",emptyList(),day,app.photos,false,{},
                    onSave={_,_,_,_,_,_,_,_->},onDelete=null) }
                await("托盘项目 1，缺失")
                tap("全部插入");await("请先重新选择");tap("知道了")
                hold("托盘项目 1，缺失");await("重新选择");await("附件暂不可用");shot("tray-lost")
                check(find(uiAutomation.rootInActiveWindow,"插入光标处")==null)
                tap("移出托盘");tap("撤销");await("托盘项目 1，缺失")
                val restored=checkNotNull(app.drafts.read(draftKey))
                check(restored.getString("body")==body && restored.attachedPhotos().isEmpty())
                check(restored.trayPhotos()==listOf(missing))
            } finally {
                show { Spacer(Modifier.size(1.dp)) }
                app.drafts.clear(draftKey)
                refs.forEach(app.photos::discardDraftPhoto)
            }
            return
        }
        if (onlyPreview) {
            fun bounds(label:String) = Rect().also { await(label).getBoundsInScreen(it) }
            fun preview(index:Int, page:String) {
                val target=bounds("放大预览样图$index")
                val tile=bounds("样图$index")
                check(target.centerX()>tile.centerX() && target.centerY()>tile.centerY())
                val down=SystemClock.uptimeMillis()
                for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                    val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,target.exactCenterX(),target.exactCenterY(),0)
                    event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                    uiAutomation.injectInputEvent(event,true)
                    event.recycle()
                }
                await(page);await("照片");tap("关闭");await("添加（1）")
            }
            var result=listOf<String>()
            val longName="名字特别长的测试相册"
            val folders=(1..8).map { DeviceAlbum("f$it",if(it==3)longName else "相册$it",images.drop(1)) }
            val catalog=DeviceAlbums(images,folders)
            fun checkColumns() {
                val first=bounds("最近照片")
                val one=bounds("相册1")
                val two=bounds("相册2")
                // Column widths may differ by a pixel. Compare row overlap, not exact text baselines.
                check(first.right <= one.left && one.right <= two.left &&
                    maxOf(first.top,one.top,two.top) < minOf(first.bottom,one.bottom,two.bottom)) { "$first $one $two" }
                check(bounds(longName).top >= one.bottom)
            }
            show { AlbumSheet(app.photos,listOf(images[2].uri),true,false,0,day,{},{},{result=it},{catalog}) }
            tap("样图0")
            preview(1,"2 / 3")
            preview(2,"3 / 3")
            preview(0,"1 / 3")
            shot("peek")
            tap("最近照片");await("选择相册");await("相册2");shot("folders")
            checkColumns()
            tap("相册1");await("样图1")
            preview(1,"1 / 2")
            tap("样图1");tap("添加（2）")
            runOnMainSync {check(result==images.take(2).map{it.uri})}
            // Dialog windows supply their own density. Exercise the folder content directly at 320 dp.
            val narrow = Density(app.resources.displayMetrics.widthPixels / 320f, 1.15f)
            val cache = android.util.LruCache<String, Bitmap>(12)
            show {
                CompositionLocalProvider(LocalDensity provides narrow) {
                    Box(Modifier.width(320.dp).background(CardPaper)) {
                        AlbumFolders(catalog, "f3", app.photos, cache, {}, {}, {})
                    }
                }
            }
            await("相册2");shot("narrow-folders");checkColumns()
            return
        }
        if (onlyEdges) {
            val original=List(12) { images[it%4].uri+"?copy=$it" }
            val cache=android.util.LruCache<String,Bitmap>(16)
            var result by mutableStateOf(original)
            show {
                Spacer(Modifier.height(64.dp))
                Box(Modifier.width(288.dp)) {
                    PhotoOrder(result,app.photos,cache,false) { result=it }
                }
            }
            await("第12张照片")
            waitForIdleSync()
            SystemClock.sleep(500)
            val a=Rect().also{await("第9张照片").getBoundsInScreen(it)}
            val b=Rect().also{await("第12张照片").getBoundsInScreen(it)}
            val left=a.left+a.width()*.20f
            val y=a.exactCenterY()
            // A stationary hold at the scroll edge must not rearrange photos.
            holdAlbumPhoto(left,y) { move ->
                await("正在移动第9张照片")
                move(left+1f,y)
                SystemClock.sleep(1350)
            }
            waitForIdleSync()
            check(result==original) { "Stationary hold moved a photo: ${result.map(original::indexOf)}" }
            // A vertical slip inside the tile isn't a tap to remove it.
            holdAlbumPhoto(b.exactCenterX(),y) { move ->
                move(b.exactCenterX(),y-b.height()*.27f)
                SystemClock.sleep(600)
            }
            waitForIdleSync()
            check(result==original) { "Vertical slip removed a photo" }
            // A deliberate drag should travel across multiple viewports in one gesture.
            holdAlbumPhoto(b.exactCenterX(),y) { move ->
                await("正在移动第12张照片")
                for(i in 1..10) {
                    move(b.exactCenterX()+(left-b.exactCenterX())*i/10f,y)
                    SystemClock.sleep(42)
                }
                await("正在移动第1张照片")
            }
            waitForIdleSync()
            check(result==listOf(original.last())+original.dropLast(1)) { "Cross-screen order: ${result.map(original::indexOf)}" }
            val first=Rect().also{await("第1张照片").getBoundsInScreen(it)}
            holdAlbumPhoto(first.exactCenterX(),first.exactCenterY()) {}
            waitForIdleSync()
            check(result==original.dropLast(1)) { "Simple tap no longer removes a photo" }
            return
        }
        if (onlyDrag) {
            var result:List<String>?=null
            val catalog=DeviceAlbums(images,emptyList())
            show { AlbumSheet(app.photos,emptyList(),true,false,0,day,{},{},{result=it},{catalog}) }
            tap("样图0"); tap("样图1"); tap("样图2")
            await("第3张照片")
            moveAlbumPhoto(::await)
            shot("order")
            tap("添加（3）")
            runOnMainSync { check(result==listOf(images[1].uri,images[2].uri,images[0].uri)) { "After drag $result" } }
            return
        }
        val covers = mutableListOf<String>()
        try {
            for (file in temps.take(2)) {
                covers += app.photos.restoreDraftPhoto(UUID.randomUUID().toString(), file.length()) { file.inputStream() }
            }
            val samples = mapOf(
                "new-diary/$token" to """{"body":"","day":${day.toEpochDay()},"photos":["${covers[0]}"]}""",
                "quick/$token" to """{"body":"终于坐上了回家的车","photos":["${covers[1]}"]}""",
                "moment/new-food/$token" to """{"body":"","kind":"Drink","drink":"燕麦拿铁","shop":"巷口咖啡","drinkTemperature":"LessIce","drinkSugar":"Three"}"""
            )
            val rows = draftSummaries(samples,emptyMap())
            var opened = ""
            var closed = false
            show { DraftBox(rows, { closed = true }, { opened = it.key }) }
            await("少冰 · 三分糖")
            await("终于坐上了回家的车")
            shot("draft-covers")
            tap("搜索草稿箱")
            await("关闭搜索")
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            SystemClock.sleep(500)
            if (find(uiAutomation.rootInActiveWindow,"关闭搜索") != null)
                sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            await("搜索草稿箱")
            tap("1 个附件")
            check((1..30).any { SystemClock.sleep(80); var ready=false
                runOnMainSync { ready=!closed && opened=="new-diary/$token" }
                ready
            }) { "Draft did not open: $opened closed=$closed" }
            show { }
        } finally {
            covers.forEach(app.photos::discardDraftPhoto)
        }
        var picked=listOf<String>()
        val albums=DeviceAlbums(images,listOf(DeviceAlbum("beach","海边相册",images.drop(1))))
        show{AlbumSheet(app.photos,emptyList(),true,false,0,day,{},{},{picked=it},{albums})}
        await("样图0")
        check(find(uiAutomation.rootInActiveWindow,"样图3")==null)
        // A sole selection from another album must remain visible and removable.
        tap("样图0");tap("最近照片");await("选择相册");tap("海边相册")
        await("样图1")
        check(find(uiAutomation.rootInActiveWindow,"样图0")==null)
        await("第1张照片")
        shot("single")
        tap("预览");await("关闭")
        check(find(uiAutomation.rootInActiveWindow,"翻到背面")==null)
        tap("关闭");tap("第1张照片");await("样图1")
        check(find(uiAutomation.rootInActiveWindow,"第1张照片")==null && picked.isEmpty())
        tap("海边相册");await("选择相册");tap("最近照片");await("样图0")
        tap("样图0");tap("样图1");tap("样图2")
        moveAlbumPhoto(::await)
        shot("order")
        tap("预览");await("1 / 3");tap("关闭")
        tap("全部照片");await("样图3")
        tap("添加（3）")
        val ordered=picked==listOf(images[1].uri,images[2].uri,images[0].uri)
        if (onlyDraftAlbum) {
            check(ordered) { "Unexpected order after drag: $picked" }
            return
        }
        var filters=SearchFilters()
        show{FilterSheet(SearchFilters(),{},{filters=it})}
        tap("开始日期");await("今天");shot("dates")
        tap("选择年月");await("选择年份");shot("months")
        tap("选择年份");await("上一组年份");shot("years")
        tap("完成");await("今天");tap("今天");await("应用筛选");tap("重置")
        tap("开心");tap("好累");tap("照片");tap("音频");shot("mood")
        tap("开始日期");tap("今天")
        tap(LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy/M/d")));tap("清除")
        tap("照片");tap("音频");tap("应用筛选")
        check(filters.from==null && filters.required.isEmpty())
        check(filters.moods==setOf(MoodFilter(RecordKind.Diary,"happy"),MoodFilter(RecordKind.Thought,"tired")))
        val entry=DiaryEntry(token,day.toEpochDay(),12345,"","换机备份检查",moods=listOf("low","happy"))
        val moment=Thought(token,12345,"Asia/Shanghai","好累",mood="tired")
        val idx=RecordSearchIndex(listOf(entry,entry.copy(id="no",moods=listOf("tired"))),
            listOf(moment,moment.copy(id="same",mood="happy")),emptyList(),emptyList())
        check(filterMoodGroups(null).sumOf{it.second.size}==14 && filterMoodGroups(RecordKind.Food).isEmpty())
        check(idx.search("",filters.copy(moods=setOf(MoodFilter(RecordKind.Thought,"happy")))).single().record.key=="thought/same")
        check(idx.search("",filters.copy(moods=setOf(MoodFilter(RecordKind.Diary,"tired")))).single().record.key=="diary/no")
        check(idx.search("",filters).size==2)
        check(idx.search("",filters.copy(from=day.toEpochDay())).single().record.key=="diary/$token")
        check(idx.search("换机",filters).size==1)
        val thisYear=LocalDate.now().year
        show{RecordSummaries(listOf(entry.copy(epochDay=day.withYear(thisYear).toEpochDay()),entry.copy(id="old",epochDay=day.withYear(thisYear-1).toEpochDay())),emptyList(),emptyList(),app.photos,{},{},{})}
        tap("翻开手记");tap("切换统计年份");await("选择年份");shot("summary-years");tap("${thisYear-1} 年")
        tap("翻开手记")
        tap("导出全年日记");await("日记册 PDF");shot("annual")
        show { PanelPage("恢复预览",{},actions={ConfirmAction("确认恢复",false){}}) {
            RestorePreviewContent(ArchiveCount(15,28,12,2,people=6,visits=3,hasReading=true,
                conflicts=listOf(DiaryConflict("a","local","backup","今天和朋友一起走到了海边。","沿着海边散步，一直走到了灯塔。",day,"正文有变化"))),
                emptyMap(),false,"",Modifier.weight(1f)){_,_->}
        } }
        await("本机版本");shot("conflict")
        val backing = DiaryConflict("kept/postcard", "other", "original", "后来我们又来过。", "第一次看海。",
            day, "照片背面 · 日记", caption="照片背面 · 海边", allowCopy=false, separateWhenCopied="entry")
        val parent = DiaryConflict("entry", "local", "backup", "回程的晚霞。", "海上日落。", day, "正文")
        val pair = ArchiveCount(0, 0, 0, 0, conflicts=listOf(parent,backing))
        val pairAnswers = mutableStateMapOf<String, RestoreChoice>()
        show {
            PanelPage("恢复预览", {}) {
                RestorePreviewContent(pair,pairAnswers,false,"",Modifier.weight(1f)) { id, choice -> pairAnswers[id] = choice }
            }
        }
        await("还有 2 项待选")
        tap("两份都留")
        await("两份记录各自保留照片背面的留言")
        await("已选完")
        uiAutomation.clearCache()
        check(find(uiAutomation.rootInActiveWindow,"照片背面 · 海边") == null)
        shot("split-backs")
        tap("保留本机")
        await("还有 1 项待选")
        tap("下一项"); await("第一次看海")
        runOnMainSync { pairAnswers[backing.id]=RestoreChoice.Backup }
        await("已选完")
        val conflicts = (1..9).map {
            DiaryConflict("id-$it", "local", "backup", "这一段留在本机。", "换机前的记录。",
                day, "正文有变化", caption = "记录第 ${it} 条")
        }
        val decisions = mutableStateMapOf<String, RestoreChoice>()
        conflicts.subList(1, 8).forEach { decisions[it.id] = RestoreChoice.Local }
        show {
            PanelPage("恢复预览", {}) {
                RestorePreviewContent(ArchiveCount(0, 0, 0, 0, conflicts = conflicts, hasReading = true),
                    decisions, false, "", Modifier.weight(1f)) { id, choice -> decisions[id] = choice }
            }
        }
        await("还有 2 项待选")
        tap("下一项"); await("记录第 1 条")
        SystemClock.sleep(750)
        tap("下一项"); await("记录第 9 条")
        runOnMainSync { decisions["id-9"] = RestoreChoice.Backup }
        await("还有 1 项待选")
        tap("下一项"); await("记录第 1 条")
        shot("restore-next")
        tap("保留本机")
        check(decisions.size == 9)
        check(find(uiAutomation.rootInActiveWindow,"下一项") == null)

        val take = EditorRecording(app.cacheDir, token)
        var inserted = 0
        try {
            val data = java.nio.ByteBuffer.allocate(44 + 32000).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            data.put("RIFF".toByteArray()).putInt(data.capacity() - 8).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(32000)
            take.start { file -> VoiceCapture({ file.writeBytes(data.array()) }, {}, { 12000 }) }
            show { RecordingSheet(take, {}) { inserted++ } }
            await("停止录音")
            shot("recording")
            tap("停止录音")
            await("播放")
            check(take.ready && take.active == null && inserted == 0)
            shot("listen")
            tap("播放"); await("暂停"); tap("暂停")
            tap("放弃录音"); await("放弃这段录音"); tap("保留录音")
            await("播放"); tap("插入录音")
            check(inserted == 1)

            // The one-tap action must run the same inspection as the preview.
            // These takes use generated bytes and never request microphone access.
            val direct = EditorRecording(app.cacheDir, UUID.randomUUID().toString())
            try {
                direct.start { file -> VoiceCapture({ file.writeBytes(data.array()) }, {}, { 0 }) }
                show { RecordingSheet(direct, {}) { inserted++ } }
                tap("结束并插入"); await("开始录音")
                check(inserted == 2)
            } finally { direct.discard() }
            val interrupted = EditorRecording(app.cacheDir, UUID.randomUUID().toString())
            var dismissed = false
            try {
                interrupted.start { file -> VoiceCapture({ file.writeBytes(byteArrayOf(1, 2)) }, {}, { 0 }) }
                show { RecordingSheet(interrupted, { dismissed = true }) { inserted++ } }
                tap("结束并插入")
                await("暂时无法读取这段录音")
                tap("重新检查"); await("暂时无法读取这段录音")
                check(inserted == 2 && interrupted.file.exists())
                tap("放弃录音"); await("放弃这段录音"); tap("放弃录音")
                runOnMainSync { check(dismissed && inserted == 2 && !interrupted.file.exists()) }
            } finally { interrupted.discard() }
        } finally { take.discard() }
        show{ BackupPage(openRecord={_,_->}){} }
        await("预计");shot("backup")
        tap("完整备份包含什么");await("会随你换机");shot("range");tap("完成")
        await("预计")
        if(find(uiAutomation.rootInActiveWindow,"导出可用内容")!=null){
            tap("导出可用内容");await("本机原草稿");shot("missing");tap("取消")
        }
        show{ JournalArtBoard() }
        shot("art")
        show{
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)){
                    DiaryScreen(diaryMoods.mapIndexed { i,mood->
                        entry.copy(id="demo$i",epochDay=day.withDayOfMonth(1+i*3).toEpochDay(),moods=listOf(mood.id),
                            markdown="在公园长椅上坐了一会儿，等风把树叶吹下来。")
                    },app.photos,emptyList(),emptyList(),{_,_,_->},{},{},day.toEpochDay(),{},onCreate={_,_->},onEdit={},onMoment={})
                }
                JournalTabs(JournalTab.Diary,true){}
            }
        }
        await("全部记录");shot("home")
        if(find(uiAutomation.rootInActiveWindow,"展开月历")!=null)tap("展开月历")
        await("收起为周历");shot("month")
        show{PanelHeading("日记",{}); DiaryMoodPicker(emptyList(),true){}}
        tap("心情");await("今日心情");shot("faces");tap("完成")
        show{BackupPage(openRecord={_,_->}){}}
        val zip=temp("zip")
        val history=app.getSharedPreferences(token,0)
        val events=mutableListOf<BackupProgress>()
        runBlocking {
            db.diaries().save(entry)
            val estimate=estimateBackup(db,app.photos,emptyMap<String,String>()).bytes
            writeCompleteBackup(db,app.photos,zip.outputStream(),history,estimate,{events.add(it)},emptyMap<String,String>()){zip.inputStream()}
            check(estimate==zip.length())
            check(events.any{!it.verifying && it.bytes>0} && events.last().verifying && events.last().fraction==1f)
            app.withBackupCopy(url(zip),true){ file,health->
                check(health.records==1)
                check(file.setLastModified(12345))
                check(file !in app.disposableFiles())
            }
        }
        val stale=File.createTempFile("journal-check-",".zip",app.cacheDir).also{temps.add(it)}
        check(stale !in app.disposableFiles())
        check(stale.setLastModified(12345))
        check(stale in app.disposableFiles() && zip !in app.disposableFiles())
        val view=Intent(Intent.ACTION_VIEW).setDataAndType(url(zip),"application/zip").setPackage(app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val send=Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,url(zip)).setPackage(app.packageName)
        check(view.resolveActivity(app.packageManager)?.className==ReceiveBackupActivity::class.java.name)
        check(send.resolveActivity(app.packageManager)?.className==ReceiveBackupActivity::class.java.name && send.incomingBackup()==url(zip))
        check(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.fromFile(zip),"application/zip").incomingBackup()==null)
        other=startActivitySync(view)
        await("确认恢复");await("备份里的生活");shot("preview")
        check(runBlocking{app.database.diaries().find(token)}==null)
        tap("返回")
        await("检查备份文件")
        check(runBlocking{app.database.diaries().find(token)}==null && zip.exists())
        val broken=temp("zip").apply{writeText("broken")}
        other=startActivitySync(Intent(view).setDataAndType(url(broken),"application/zip"))
        await("无法打开备份");shot("broken");tap("返回")
        check(ordered){"Incorrect order $picked"}
    } finally{
        runOnMainSync {other?.finish();screen.finish()}
        waitForIdleSync()
        temps.forEach{it.delete()}
        db.close()
        app.deleteSharedPreferences(token)
    }
}

private fun Instrumentation.moveAlbumPhoto(await:(String)->Node) {
    waitForIdleSync()
    val a=Rect().also{await("第1张照片").getBoundsInScreen(it)}
    val b=Rect().also{await("第3张照片").getBoundsInScreen(it)}
    holdAlbumPhoto(a.exactCenterX(),a.exactCenterY()) { move ->
        await("正在移动第1张照片")
        for(i in 1..14) {
            move(a.exactCenterX()+(b.exactCenterX()-a.exactCenterX())*i/14f,a.exactCenterY())
            SystemClock.sleep(42)
        }
        await("正在移动第3张照片")
    }
}

private fun Instrumentation.holdAlbumPhoto(x0:Float,y0:Float,gesture:((Float,Float)->Unit)->Unit) {
    val start=SystemClock.uptimeMillis()
    var px=x0
    var py=y0
    fun send(action:Int) {
        val finger=MotionEvent.PointerProperties().apply { id=0;toolType=MotionEvent.TOOL_TYPE_FINGER }
        val at=MotionEvent.PointerCoords().apply {
            x=px;y=py
            pressure=if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) 0f else 1f
            size=.1f
        }
        val event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,1,arrayOf(finger),arrayOf(at),
            0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
        try { check(uiAutomation.injectInputEvent(event,true)) } finally { event.recycle() }
    }
    send(MotionEvent.ACTION_DOWN)
    var released=false
    try {
        gesture { x,y -> px=x;py=y;send(MotionEvent.ACTION_MOVE) }
        send(MotionEvent.ACTION_UP)
        released=true
    } finally {
        if(!released)send(MotionEvent.ACTION_CANCEL)
    }
}
