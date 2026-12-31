package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Parcel
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Person
import kotlinx.coroutines.runBlocking
import com.localdiary.android.data.Keepsake
import com.localdiary.android.data.Thought
import java.io.File
import java.util.concurrent.atomic.AtomicReference

internal fun Instrumentation.verifyTopicSelectionUi() = verifyLinkSelectionUi(false)
internal fun Instrumentation.verifyQuickTopics() = verifyLinkSelectionUi(false, quickTopics=true)
internal fun Instrumentation.verifyPersonSelectionUi() = verifyLinkSelectionUi(true)

internal fun Instrumentation.verifyWishSelectionUi() = verifyLinkSelectionUi(false, wish=true)

private fun verifyCollectionSnapshot(kind: String) {
    fun store() = CollectionSnapshotStore(LinkEditStore(), LongTextStore())
    fun verifyBounded(saved: android.os.Bundle) {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(saved)
            check(parcel.dataSize() < 72 * 1024)
        } finally { parcel.recycle() }
    }
    val keys = (1..8800).map { "thought/$it" }
    val base = Keepsake("winter", kind, "海边", "拾贝壳", listOf(keys[2], "diary/in-bin"),
        createdAt = 17L, completedAt = if (kind == "wish") 24L else null,
        epochDay = if (kind == "wish") 0L else null, topicIcon = if (kind == "topic") "happy" else null)
    val original = store()
    val saved = original.save(CollectionSnapshot(base), keys)
    check(store().restore(kind, base.id, emptyList(), saved) == CollectionSnapshot(base))
    val other = store().restore(kind, "another", keys, saved)
    check(other.linksMissing && other.row.recordKeys.isEmpty() && other.row.title.isEmpty())
    val many = base.copy(recordKeys = keys.take(8192), title = "题".repeat(8192), note = "字".repeat(8192))
    val dense = original.save(CollectionSnapshot(many), keys)
    verifyBounded(dense)
    check(store().restore(kind, base.id, keys.reversed(), dense) == CollectionSnapshot(many))
    val missing = store().restore(kind, base.id, keys.drop(1), dense)
    check(missing.linksMissing && missing.row.recordKeys.isEmpty() && missing.row.title == many.title)
    check(store().restore(kind, base.id, keys, original.save(missing, keys)).linksMissing)
    val large = base.copy(recordKeys = keys, note = "长".repeat(80_000))
    val huge = original.save(CollectionSnapshot(large), keys)
    verifyBounded(huge)
    check(original.restore(kind, base.id, keys, huge) == CollectionSnapshot(large))
    val lost = store().restore(kind, base.id, keys, huge)
    check(lost.linksMissing && lost.row.recordKeys.isEmpty() && lost.row.note.isEmpty())
}

private fun Instrumentation.verifyLinkSelectionUi(person:Boolean,wish:Boolean=false,quickTopics:Boolean=false) {
    if (!person) verifyCollectionSnapshot(if (wish) "wish" else "topic")
    val activity=startActivitySync(Intent(targetContext,MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    val base=Keepsake("winter",if(wish)"wish" else "topic","冬日散步",createdAt=1_700_000_000_000L)
    val copyLabel=if(wish)"另存为新小事" else "另存为新专题"
    val topic=mutableStateOf(base)
    val removed=mutableStateOf(false)
    val deletionRendered=java.util.concurrent.CountDownLatch(1)
    val one=Thought("first",1_700_000_000_000L,"UTC","看见一只小猫")
    val two=one.copy(id="second",text="海边晒太阳",createdAt=one.createdAt+10_000)
    val rows=mutableStateOf(revisitRecords(emptyList(),listOf(one,two)))
    val friend=Person("ui-friend","林禾")
    val db=Room.inMemoryDatabaseBuilder(targetContext,DiaryDatabase::class.java).build()
    val visible=mutableStateOf(true)
    val result=AtomicReference<Keepsake?>(null)
    fun find(label:String,editable:Boolean=false):Node {
        fun match(n:Node?):Node? {
            if(n==null)return null
            // An exact hit shares its label with the query. Tap the actual result.
            if(quickTopics && !editable && n.isEditable) return null
            val matches = if (editable) n.isEditable && n.isEnabled &&
                n.actionList.any { it.id == Node.ACTION_SET_TEXT }
                else n.text?.toString()==label || n.contentDescription?.toString()==label
            if(n.isVisibleToUser && matches)return n
            for(i in 0 until n.childCount)match(n.getChild(i))?.let { return it }
            return null
        }
        val end=SystemClock.uptimeMillis()+30_000
        do {
            uiAutomation.clearCache()
            match(uiAutomation.rootInActiveWindow?.takeIf{it.packageName?.toString()==targetContext.packageName})?.let{return it}
            SystemClock.sleep(130)
        } while(SystemClock.uptimeMillis()<end)
        error("没找到 "+label)
    }
    fun tap(label:String) {
        var node=find(label)
        while(!node.isClickable)node=node.parent ?: error("无法点击 "+label)
        check(node.isEnabled && node.performAction(Node.ACTION_CLICK))
        SystemClock.sleep(500)
    }
    fun shot(label:String){
        if(!targetContext.packageName.endsWith(".daycheck"))return
        uiAutomation.clearCache()
        check(uiAutomation.rootInActiveWindow?.packageName?.toString()==targetContext.packageName)
        val image=checkNotNull(uiAutomation.takeScreenshot())
        try {
            File(targetContext.cacheDir,"topic-pick-$label.png").outputStream().use{
                check(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        }finally{image.recycle()}
    }
    try {
        if(quickTopics) {
            val owner="diary/selected"
            val previous=base.copy(title="夜宵", recordKeys=listOf(owner), createdAt=1L)
            val target=base.copy(id="train",title="末班车",createdAt=2L)
            runBlocking {
                db.keepsakes().save(previous)
                db.keepsakes().save(target)
                for(i in 1..30) db.keepsakes().save(base.copy(id="more-$i",title="末班车沿途 $i",createdAt=100L+i))
            }
            val staged=AtomicReference<TopicChanges?>()
            runOnMainSync {
                activity.setContent {
                    WarmTheme {
                        val density=LocalDensity.current
                        CompositionLocalProvider(LocalDensity provides Density(density.density,1.6f),
                            LocalAnnualDatabase provides db) {
                            TopicShortcut(owner,{},{},stage={staged.set(it)})
                        }
                    }
                }
            }
            fun search(text:String) {
                // The placeholder also exposes this text. Act on the actual input.
                val field=find("搜索专题",editable=true)
                check(field.performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
                }))
            }
            tap("夜宵")
            find("夜宵")
            search("末班车")
            tap("末班车")
            find("1 条记录")
            shot("exact")
            search("海边书屋")
            tap("新建「海边书屋」")
            find("专题名称",editable=true)
            tap("选用新专题")
            find("海边书屋")
            shot("new")
            tap("确认专题")
            runOnMainSync {}
            val edits=checkNotNull(staged.get())
            val pending=edits.created.single()
            check(pending.title=="海边书屋" && edits.removed==setOf(previous.id))
            check(edits.added==setOf(target.id,pending.id))
            check(runBlocking { db.keepsakes().snapshot().size }==32)
            return
        }
        if(person)runBlocking {
            db.personal().save(friend)
            db.thoughts().save(one)
            db.thoughts().save(two)
        }
        runOnMainSync {
            activity.setContent {
                WarmTheme {
                    val holder=rememberSaveableStateHolder()
                    val density=LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density,if(person)1f else 1.25f),
                        LocalAnnualDatabase provides db){
                        if(visible.value)holder.SaveableStateProvider("editor"){
                            Column(Modifier.fillMaxSize().systemBarsPadding()){
                                if(person)PersonDetail(friend,rows.value.map{it.source},PersonMatches(emptyList(),emptyList()),
                                    emptyList(),rows.value.mapNotNull{it.moment},{},{},{},{_,_->})
                                else {
                                    val deleted=removed.value
                                    CollectionEditPage(base.kind,topic.value.id,topic.value.takeUnless { deleted },
                                        rows.value,false,{}) { result.set(it) }
                                    if(deleted) SideEffect { deletionRendered.countDown() }
                                }
                            }
                        } else Text("暂离编辑")
                    }
                }
            }
        }
        tap("关联记录")
        tap("看见一只小猫")
        find("关联记录 · 1")
        if(person) {
            tap("海边晒太阳")
            tap("确认关联")
            find("关联 2 条记录")
            runOnMainSync { visible.value=false }
            find("暂离编辑")
            runOnMainSync { visible.value=true }
            find("关联 2 条记录")
            shot("person")
            runBlocking { check(db.trash().trashThought(one.id,System.currentTimeMillis())==1) }
            runOnMainSync {rows.value=revisitRecords(emptyList(),listOf(two))}
            tap("核对记录")
            find("关联记录 · 1")
            check(runBlocking {db.personal().person(friend.id)}==friend)
            tap("确认关联")
            find("关联 1 条记录")
            tap("见面")
            find("共同记录 · 0")
            check(runBlocking {db.personal().person(friend.id)}==friend.copy(meetings=listOf("thought/second")))
            return
        }
        runOnMainSync { visible.value=false }
        find("暂离编辑")
        runOnMainSync { visible.value=true }
        find("关联记录 · 1")
        shot(if(wish)"wish-restored" else "restored")
        runOnMainSync {rows.value=revisitRecords(emptyList(),listOf(two))}
        find("核对记录")
        shot(if(wish)"wish-review" else "review")
        tap("核对记录")
        tap("海边晒太阳")
        find("关联记录 · 1")
        tap("确认关联")
        find("已选 1 条")
        runOnMainSync {topic.value=base.copy(title="冬日海边")}
        tap("使用最新内容")
        find("冬日海边")
        tap("保存")
        check(result.get()?.recordKeys==listOf("thought/second") && result.get()?.title=="冬日海边")
        result.set(null)
        if(wish) {
            runOnMainSync {topic.value=topic.value.copy(completedAt=1_710_000_000_000L,epochDay=19791L)}
            find("已完成")
            tap("保存")
            check(result.get()?.completedAt==1_710_000_000_000L && result.get()?.epochDay==19791L)
            result.set(null)
        }
        runOnMainSync {removed.value=true}
        // Both versions of the editor have a Save button. Wait for the frame
        // with the missing source rather than tapping the old handler.
        check(deletionRendered.await(15,java.util.concurrent.TimeUnit.SECONDS))
        tap("保存")
        find(copyLabel)
        check(result.get()==null)
        tap(copyLabel)
        val copy=checkNotNull(result.get())
        check(copy.id!=base.id && copy.recordKeys==listOf("thought/second"))
        if(wish)check(copy.kind=="wish" && copy.createdAt==base.createdAt &&
            copy.completedAt==1_710_000_000_000L && copy.epochDay==19791L)

        // One existing link, one unsaved addition. Remove the original while
        // the editor is out of composition, then recover both in a new copy.
        result.set(null)
        val linked=topic.value.copy(id="sea",title="听海",note="冬日的风",recordKeys=listOf("thought/first"))
        runOnMainSync {
            rows.value=revisitRecords(emptyList(),listOf(one,two))
            topic.value=linked
            removed.value=false
        }
        find("听海")
        tap("关联记录")
        tap("海边晒太阳")
        find("关联记录 · 2")
        tap("确认关联")
        find("已选 2 条")
        runOnMainSync { visible.value=false }
        find("暂离编辑")
        runOnMainSync { removed.value=true; visible.value=true }
        find("已选 2 条")
        find("听海")
        tap("保存")
        find(copyLabel)
        check(result.get()==null)
        tap(copyLabel)
        val rescued=checkNotNull(result.get())
        check(rescued.id!=linked.id && rescued.title==linked.title && rescued.note==linked.note)
        check(rescued.recordKeys==listOf("thought/first","thought/second"))
        if(wish)check(rescued.createdAt==linked.createdAt && rescued.epochDay==linked.epochDay &&
            rescued.completedAt==linked.completedAt)
        if(!wish) {
            runBlocking { db.personal().save(friend) }
            val walks=List(36) { i -> one.copy(id="walk-$i", text="和林禾看海 ${100+i}",
                createdAt=one.createdAt-60_000L*i) }
            val all=revisitRecords(listOf(DiaryEntry("latest",20_000L,1_728_000_000_000L,"","最新的日记")),
                walks+one.copy(id="coffee",text="林禾喝咖啡",createdAt=one.createdAt+60_000L)+two.copy(text="单独散步",createdAt=one.createdAt+120_000L))
            val source=mutableStateOf(all)
            val owner=mutableStateOf("topic/first")
            val busy=mutableStateOf(false)
            runOnMainSync {
                activity.setContent {
                    WarmTheme {
                        val holder=rememberSaveableStateHolder()
                        CompositionLocalProvider(LocalAnnualDatabase provides db) {
                            if(visible.value)holder.SaveableStateProvider("picker"){
                                RevisitRecordPicker(source.value,emptySet(),true,{error("unexpected close")},
                                    owner=owner.value,busy=busy.value){}
                            } else Text("暂离选择")
                        }
                    }
                }
            }
            fun search(text:String) {
                check(find("查找日期、内容",editable=true).performAction(Node.ACTION_SET_TEXT,android.os.Bundle().apply {
                    putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)
                }))
            }
            fun top(node:Node)=Rect().also{node.getBoundsInScreen(it)}.top
            tap("碎碎念")
            tap("按人物筛选")
            tap(friend.name)
            search("看海")
            find("全选这 36 条")
            var list=find(walks.first().text)
            while(!list.isScrollable)list=list.parent ?: error("Missing record picker list")
            check(list.performAction(Node.ACTION_SCROLL_FORWARD))
            SystemClock.sleep(900)
            uiAutomation.clearCache()
            val markers=mutableListOf<Node>()
            fun collect(n:Node?) {
                if(n==null)return
                if(n.isVisibleToUser && n.text?.startsWith("和林禾看海 ")==true)markers.add(n)
                for(i in 0 until n.childCount)collect(n.getChild(i))
            }
            collect(uiAutomation.rootInActiveWindow)
            check(markers.isNotEmpty())
            val middle=markers.sortedBy(::top)[markers.size/2]
            val text=middle.text.toString()
            val offset=top(middle)
            check(text!=walks.first().text)
            runOnMainSync { visible.value=false }
            find("暂离选择")
            // Room can supply people before the original entries have loaded.
            runOnMainSync { source.value=emptyList();visible.value=true }
            find("还没有可以关联的记录")
            runOnMainSync { source.value=all }
            find("全选这 36 条")
            check(kotlin.math.abs(top(find(text))-offset)<=3) { "Lost the selected person's search position" }
            tap("清空搜索")
            find("林禾喝咖啡")
            tap("清除人物筛选")
            tap("单独散步")
            find("关联记录 · 1")
            tap("按人物筛选")
            tap(friend.name)
            search("咖啡")
            find("全选这 1 条")
            runOnMainSync { busy.value=true }
            waitForIdleSync()
            SystemClock.sleep(300)
            check(generateSequence(find("返回")){it.parent}.any{!it.isEnabled}) { "Back enabled during save" }
            runOnMainSync { visible.value=false }
            find("暂离选择")
            runOnMainSync { owner.value="topic/second";busy.value=false;visible.value=true }
            find("关联记录")
            find("最新的日记")
        }
    } finally {
        runOnMainSync {activity.finish()}
        db.close()
    }
}
