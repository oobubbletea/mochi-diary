package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.localdiary.android.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.*
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipFile
import java.util.concurrent.atomic.AtomicReference

internal fun Instrumentation.verifyPhotoBookmarks() = runBlocking {
    val app = targetContext.applicationContext as DiaryApplication
    val root = File(app.cacheDir, "bookmark-" + UUID.randomUUID()).apply { mkdirs() }
    val ctx = object : ContextWrapper(app) {
        override fun getFilesDir() = root
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(root.name + name, mode)
    }
    val files = LocalPhotos(ctx)
    val db = Room.inMemoryDatabaseBuilder(ctx, DiaryDatabase::class.java).build()
    val dest = Room.inMemoryDatabaseBuilder(ctx, DiaryDatabase::class.java).build()
    fun picture(pose: Pose, color: Long): String {
        val bitmap = Bitmap.createBitmap(400, 444, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color.toInt())
        MochiArtist().paint(Canvas(bitmap),400f,444f,pose,1.4f)
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes)
        bitmap.recycle()
        return files.importOriginal(bytes.toByteArray().inputStream())
    }
    try {
        val now = System.currentTimeMillis()
        val refs = listOf(picture(Pose.Read,0xffedf2f6), picture(Pose.Iced,0xffedf5f0), picture(Pose.Hot,0xfff7f2eb))
        val movie = File(root,"sample.mp4")
        renderCanvasMovie(movie,320,240,10,12) { canvas, i -> canvas.drawColor(0xff6789aa.toInt()+i) }
        val clips = sampleMedia(root,files,movie)
        val diary = DiaryEntry("d", LocalDate.now().toEpochDay(), now, "", "日记", photos=refs+clips)
        val voiced = DiaryPhotoLayout(listOf("前后"), emptyList()).insertGallery(0, 1, refs)
            .withVoice(refs.last(), clips.first())
        val page = diary.copy(markdown=voiced.body, photos=voiced.photos, photoOffsets=voiced.offsets)
        val voiceTarget = checkNotNull(page.bookmarkTarget("音频", "", clips.first()))
        val gallery = voiced.readablePieces()[voiceTarget.piece] as DiaryPiece.Gallery
        check(gallery.refs.indexOf(voiceTarget.ref) == 2) { "录音收藏没有跳回第三张照片" }
        check(voiceTarget == page.bookmarkTarget("照片", "", refs.last()))
        check(diary.bookmarkTarget("音频", "", clips.first())?.ref == clips.first())
        val thought = Thought("t", now, "Asia/Shanghai", "", photos=listOf(refs[1]))
        val meal = thought.copy(id="m", text="吃喝", isFood=true, foodDetails=FoodDetails(FoodKind.Meal), photos=listOf(refs[2]))
        db.diaries().save(diary)
        db.thoughts().save(thought)
        db.thoughts().save(meal)
        val records = revisitRecords(listOf(diary), listOf(thought,meal)).associateBy { it.source.key }
        val originals = File(root,"photos").list()!!.toSet()
        val bookmarks = listOf("diary/d","thought/t","food/m").mapIndexed { i, source ->
            val item = Keepsake("favorite-"+i,"favorite","照片",recordKeys=listOf(source))
            db.saveMediaBookmark(files,item,refs[i])
            val saved = db.keepsakes().find(item.id)!!
            check(saved.photos.isEmpty() && saved.archiveRow().keptRow()==saved)
            val key = saved.sourcePhotoKey!!
            check(files.resolveBookmark(records.getValue(source).photos.reversed(), key)==refs[i])
            check(files.resolveBookmark(refs-refs[i],key)==null)
            saved
        }
        val linkedClips = listOf("音频","视频","照片").mapIndexed { index, label ->
            val row = Keepsake("linked-"+index,"favorite",label,recordKeys=listOf("diary/d"))
            check(db.saveMediaBookmark(files,row,clips[index]))
            check(!db.saveMediaBookmark(files,row.copy(id="repeat-"+index),clips[index]))
            val saved = db.keepsakes().find(row.id)!!
            check(saved.photos.isEmpty())
            check(files.resolveBookmark(diary.photos.reversed(),saved.sourcePhotoKey!!)==clips[index])
            check(files.resolveBookmark(diary.photos-clips[index],saved.sourcePhotoKey!!)==null)
            saved
        }
        check(db.keepsakes().snapshot().size==6)
        check(!db.saveMediaBookmark(files,bookmarks[0].copy(id="again"),refs[0]))
        check(runCatching { db.saveMediaBookmark(files,bookmarks[0].copy(id="wrong-type"),clips[1]) }.isFailure)
        check(File(root,"photos").list()!!.toSet()==originals)
        val first = bookmarks.first()
        val legacy = first.copy(sourcePhotoKey=null,photos=listOf(refs.first()))
        check(legacy.archiveRow().keptRow()==legacy)
        db.recycle(first)
        db.restorePersonal(db.trash().observe().first().single())
        check(db.keepsakes().find(first.id)==first && files.original(refs.first()).exists())
        db.diaries().save(diary.copy(deletedAt=now))
        check(runCatching { db.saveMediaBookmark(files,first.copy(id="bad"),refs.first()) }.isFailure)
        check(db.trash().restore("d",true,now))
        check(runCatching { db.saveMediaBookmark(files,bookmarks[1].copy(id="foreign"),refs.first()) }.isFailure)
        val zip = File(root,"backup.zip")
        zip.outputStream().use { exportJournal(db,files,it,draftSnapshot=emptyMap<String,String>()) }
        ZipFile(zip).use { z -> check(z.entries().asSequence().none { it.name.startsWith("keepsakes/photos/") }) }
        check(readJournal(dest,files,zip,true).keepsakes==6)
        val restored = revisitRecords(dest.diaries().snapshot(),dest.thoughts().snapshot()).associateBy { it.source.key }
        for (bookmark in bookmarks + linkedClips) {
            check(dest.keepsakes().find(bookmark.id)==bookmark)
            val record = restored.getValue(bookmark.recordKeys.single())
            val ref = files.resolveBookmark(record.photos,bookmark.sourcePhotoKey!!)
            check(ref != null && ref !in refs)
        }
        check(readJournal(dest,files,zip,false).keepsakes==0)
        dest.recycle(first)
        val previous = dest.trash().observe().first().single()
        val sameRef = restored.getValue("diary/d").photos.first()
        check(dest.saveMediaBookmark(files, first.copy(id="new-id",sourcePhotoKey=null), sameRef))
        check(dest.restorePersonal(previous).contains("已收藏"))
        check(dest.keepsakes().snapshot().size==6)
        check(readJournal(dest,files,zip,false).keepsakes==0)
        check(readJournal(dest,files,zip,true).keepsakes==0)
        check(dest.keepsakes().snapshot().size==6)
        check(db.saveMediaBookmark(files, Keepsake("also","favorite","照片",recordKeys=listOf("diary/d")),refs[1]))
        // Diary and thought reuse an identical file. Notes belong to the record selected on entry.
        val shared=refs[1]
        val thoughtBack=checkNotNull(db.postcard(files,shared,"thought/t"))
        val diaryBack=checkNotNull(db.postcard(files,shared,"diary/d"))
        db.writePostcard(shared,thoughtBack,"等公交的时候拍的")
        db.writePostcard(shared,diaryBack,"这里下过一场雨")
        val currentThought=checkNotNull(db.postcard(files,shared,"thought/t"))
        val currentDiary=checkNotNull(db.postcard(files,shared,"diary/d"))
        check(currentThought.row?.note=="等公交的时候拍的" && currentDiary.row?.note=="这里下过一场雨")
        check(db.postcard(files,shared,"food/t")==null && db.postcard(files,shared,"diary/unknown")==null)
        val hits=RecordSearchIndex(listOf(diary),listOf(thought),listOf(meal),emptyList())
            .searchIncludingBacks("等公交",SearchFilters(photoBacks=true),files,null,db.keepsakes().snapshot())
        check(hits.single().let{it.record.key=="thought/t" && it.backId==currentThought.row?.id && it.previewRef==shared})
        db.thoughts().save(thought.copy(deletedAt=System.currentTimeMillis()))
        check(db.postcard(files,shared,"thought/t")==null)
        check(runCatching{db.writePostcard(shared,currentThought,"不能误写到日记")}.isFailure)
        db.thoughts().save(thought)
        db.writePostcard(shared,currentThought,"")
        check(db.postcard(files,shared,"diary/d")==currentDiary)
        db.writePostcard(shared,currentDiary,"")
        val screen = startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            verifyBookmarkNavigation(screen, files, restored, refs)
            fun find(node: Node?): Node? {
                if (node == null) return null
                if (node.text?.contains("查看原记录")==true || node.contentDescription?.contains("查看原记录")==true) return node
                for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
                return null
            }
            fun awaitPhoto(): Node {
                repeat(60) {
                    uiAutomation.clearCache()
                    find(uiAutomation.rootInActiveWindow)?.let { return it }
                    SystemClock.sleep(100)
                }
                error("Missing photo bookmark, window=" + uiAutomation.rootInActiveWindow?.packageName)
            }
            val opened = AtomicReference<Pair<String,Boolean>>()
            runOnMainSync { screen.setContent { WarmTheme {
                Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    bookmarks.forEach { item ->
                        MediaBookmarkRow(item,records.getValue(item.recordKeys.single()),files,false,
                            { id,d -> opened.set(id to d) },{error("legacy")},{error("removed")})
                    }
                }
            } } }
            SystemClock.sleep(1600)
            val bitmap = checkNotNull(uiAutomation.takeScreenshot())
            File(app.cacheDir,"photo-bookmark.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
            for (bookmark in bookmarks + linkedClips) {
                val source = records.getValue(bookmark.recordKeys.single())
                opened.set(null)
                runOnMainSync { screen.setContent { WarmTheme {
                    Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().padding(16.dp)) {
                        MediaBookmarkRow(bookmark,source,files,false,{ id,d -> opened.set(id to d) },{error("legacy")},{error("removed")})
                    }
                } } }
                SystemClock.sleep(600)
                var target = awaitPhoto()
                while (!target.isClickable) target=checkNotNull(target.parent)
                check(target.performAction(Node.ACTION_CLICK))
                waitForIdleSync()
                check(opened.get()==(source.source.key.substringAfter('/') to (source.source.type=="日记")))
            }
            fun locate(n: Node?, label: String): Node? {
                if (n == null) return null
                if (n.text?.toString()==label || n.contentDescription?.toString()==label) return n
                for (i in 0 until n.childCount) locate(n.getChild(i),label)?.let {return it}
                return null
            }
            fun tap(label: String) {
                repeat(45) {
                    uiAutomation.clearCache()
                    var node = locate(uiAutomation.rootInActiveWindow,label)
                    while (node != null && !node.isClickable) node = node.parent
                    if (node != null && node.isEnabled && node.performAction(Node.ACTION_CLICK)) {
                        SystemClock.sleep(350)
                        return
                    }
                    SystemClock.sleep(100)
                }
                error("Cannot click " + label)
            }
            val arrival = androidx.compose.runtime.mutableStateOf<String?>(refs.first())
            runOnMainSync { screen.setContent { WarmTheme {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    DiaryPhotoGallery(gallery, files, onView={}, enabled=false,
                        voices=voiced.voices, initialRef=arrival.value)
                }
            } } }
            fun awaitPage(label: String) {
                repeat(50) {
                    uiAutomation.clearCache()
                    if (locate(uiAutomation.rootInActiveWindow, label) != null) return
                    SystemClock.sleep(100)
                }
                error("没有定位到相册页 $label")
            }
            awaitPage("1 / 3")
            runOnMainSync { arrival.value = voiceTarget.ref }
            awaitPage("3 / 3")
            val chosen = AtomicReference<Pair<String,String?>>()
            val mixed = records.getValue("diary/d")
            runOnMainSync { screen.setContent { WarmTheme {
                FavoriteComposer(mixed,files,false,{}) { title, _, ref -> chosen.set(title to ref) }
            } } }
            for ((index, label) in listOf("音频","视频","照片").withIndex()) {
                tap(label)
                if (label == "照片") tap("照片 4")
                tap("保存收藏")
                check(chosen.get()==(label to clips[index])) { "Wrong selection " + chosen.get() }
            }
            chosen.set(null)
            runOnMainSync { screen.setContent { WarmTheme {
                FavoriteComposer(records.getValue("thought/t"),files,false,{}) { title, _, ref -> chosen.set(title to ref) }
            } } }
            // The previous full-screen sheet also has a "保存收藏" action.
            // Wait for the new record's picker before activating it.
            val targetRecord = records.getValue("thought/t").source
            awaitPage(targetRecord.date.compactDate() + "  ·  " + targetRecord.type)
            awaitPage("照片 1")
            tap("保存收藏")
            check(chosen.get()==("照片" to refs[1])) { "Wrong single photo choice: " + chosen.get()?.first }
            db.writePostcard(shared,thoughtBack,"小路上的晚霞")
            db.writePostcard(shared,diaryBack,"另一篇的留言")
            runOnMainSync { screen.setContent { WarmTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalAnnualDatabase provides db) {
                    PhotoViewer(files,shared,startOnBack=true,sourceKey=hits.single().record.key) {}
                }
            } } }
            val limit=SystemClock.elapsedRealtime()+12000
            do {
                uiAutomation.clearCache()
                val root=uiAutomation.rootInActiveWindow
                check(locate(root,"另一篇的留言")==null)
                if(locate(root,"小路上的晚霞")!=null)break
                check(SystemClock.elapsedRealtime()<limit) { "照片背面没有显示搜索命中的记录" }
                SystemClock.sleep(120)
            } while(true)
        } finally { runOnMainSync { screen.finish() } }
    } finally {
        db.close()
        dest.close()
        for (name in listOf("diary-drafts","draft-attachment-sources","attachment-images")) app.deleteSharedPreferences(root.name+name)
        root.deleteRecursively()
    }
}
