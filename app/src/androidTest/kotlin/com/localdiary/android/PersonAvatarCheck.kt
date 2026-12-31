package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.localdiary.android.data.DiaryDatabase
import com.localdiary.android.data.Person
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking

internal fun Instrumentation.verifyPersonAvatars() {
    val app = targetContext.applicationContext as DiaryApplication
    val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    fun search(n: Node?, text: String): Node? {
        if (n == null) return null
        if (n.text?.toString() == text || n.contentDescription?.toString() == text) return n
        for (i in 0 until n.childCount) search(n.getChild(i), text)?.let { return it }
        return null
    }
    fun tap(label: String) {
        val deadline = SystemClock.uptimeMillis() + 6000
        do {
            if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.clearCache()
            var n = search(uiAutomation.rootInActiveWindow, label)
            while (n != null) {
                if (n.isClickable && n.performAction(Node.ACTION_CLICK)) { SystemClock.sleep(250); return }
                n = n.parent
            }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        error("没有点到：$label")
    }
    fun capture(name: String) {
        waitForIdleSync()
        SystemClock.sleep(750)
        val image = requireNotNull(uiAutomation.takeScreenshot())
        try { File(app.cacheDir, "avatar-$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        } } finally { image.recycle() }
    }
    val db = Room.inMemoryDatabaseBuilder(targetContext, DiaryDatabase::class.java).build()
    val archive = File.createTempFile("avatar-", ".zip", app.cacheDir)
    val saved = CompletableFuture<String>()
    try {
        check(AvatarLook.decode("v1/PORTRAIT/LILAC/SMILING/GLASSES/FLAT/BUN") ==
            AvatarLook(tint = AvatarTint.LILAC, face = AvatarFace.SMILING,
                shape = AvatarShape.FLAT, glasses = AvatarGlasses.ROUND))
        val oldFlower = AvatarLook.decode("v3/PORTRAIT/RICE/SHY/FLOWER/FLAT/BUN/COPPER/ROUND")
        check(oldFlower.decorations == setOf(AvatarTrim.FLOWER) && oldFlower.trim == AvatarTrim.NONE)
        val oldAction = AvatarLook.decode("v3/CLASSIC/MIST/SLEEPY/TERMINAL/ROUND/NONE/TAUPE/NONE")
        check(oldAction.trim == AvatarTrim.TERMINAL && oldAction.decorations.isEmpty())
        val classic = AvatarLook(tint = AvatarTint.RICE, shape = AvatarShape.FLAT)
        runOnMainSync { activity.setContent { WarmTheme {
            Box(Modifier.fillMaxSize().background(Paper)) {
                AvatarStudio(classic.encode(), close = {}) { saved.complete(it) }
            }
        } } }
        tap("表情")
        tap("认真")
        tap("动作")
        tap("做实验")
        tap("配饰")
        tap("小自然")
        tap("小云朵")
        tap("小雏菊")
        tap("小雏菊")
        tap("郁金香")
        tap("小雏菊")
        tap("眼镜")
        tap("圆眼镜")
        tap("穿戴")
        tap("围巾")
        tap("动作")
        tap("敲键盘")
        tap("做实验")
        tap("配饰")
        tap("小自然")
        tap("动作")
        tap("无动作")
        capture("multi-editor")
        tap("保存头像")
        val code = saved.get(4, TimeUnit.SECONDS)
        val expected = classic.copy(face = AvatarFace.FOCUSED, trim = AvatarTrim.NONE,
            glasses = AvatarGlasses.ROUND, decorations = setOf(AvatarTrim.CLOUD, AvatarTrim.FLOWER, AvatarTrim.SCARF))
        check(AvatarLook.decode(code) == expected)
        check(expected.toggleDecoration(AvatarTrim.CLOUD).decorations == setOf(AvatarTrim.FLOWER,AvatarTrim.SCARF))

        runOnMainSync { activity.setContent { WarmTheme {
            Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White).padding(top = 70.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                val same = AvatarLook(tint = AvatarTint.BLUE, face = AvatarFace.SLEEPY,
                    glasses = AvatarGlasses.ROUND, decorations = setOf(AvatarTrim.CLOUD,AvatarTrim.FLOWER))
                val samples = (listOf("无动作 · 正面" to AvatarTrim.NONE) + avatarActions)
                    .map { (label, trim) -> label to same.copy(trim = trim) }
                for (row in samples.chunked(2)) Row {
                    for ((label,sample) in row) Column(Modifier.padding(8.dp),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                        MochiAvatar(sample,Modifier.size(108.dp))
                        androidx.compose.material3.Text(label)
                        MochiAvatar(sample,Modifier.padding(top = 12.dp).size(44.dp))
                    }
                }
            }
        } } }
        capture("multi-study")
        val everydaySaved=CompletableFuture<String>()
        runOnMainSync {activity.setContent {WarmTheme {
            AvatarStudio(AvatarLook().encode(),{}) {everydaySaved.complete(it)}
        }}}
        tap("配饰");tap("白色入耳");tap("银色耳钉");tap("一字夹")
        capture("everyday-editor")
        tap("保存头像")
        val everyday=AvatarLook.decode(everydaySaved.get(4,TimeUnit.SECONDS))
        check(everyday.decorations==setOf(AvatarTrim.EARBUDS,AvatarTrim.STUDS,AvatarTrim.BOBBY_PIN))
        val headphones=everyday.toggleDecoration(AvatarTrim.HEADPHONES)
        check(AvatarTrim.EARBUDS !in headphones.decorations && AvatarTrim.STUDS in headphones.decorations)
        val buds=headphones.toggleDecoration(AvatarTrim.DARK_EARBUDS)
        check(AvatarTrim.HEADPHONES !in buds.decorations && AvatarTrim.DARK_EARBUDS in buds.decorations)
        check(AvatarLook.decode(buds.encode())==buds)
        runOnMainSync {activity.setContent {WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().padding(16.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                androidx.compose.material3.Text("日常穿戴",style=androidx.compose.material3.MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(18.dp))
                val pieces=listOf(AvatarTrim.EARBUDS,AvatarTrim.DARK_EARBUDS,AvatarTrim.STUDS,AvatarTrim.PEARL_STUDS,AvatarTrim.HOOPS,AvatarTrim.BOBBY_PIN,AvatarTrim.SNAP_CLIP,AvatarTrim.PLAIN_HEADBAND)
                val samples=pieces.map{it.label to AvatarLook(decorations=setOf(it))} + ("组合搭配" to everyday)
                for(row in samples.chunked(3)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    for((label,look) in row) Column(Modifier.padding(vertical=12.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                        MochiAvatar(look,Modifier.size(94.dp))
                        androidx.compose.material3.Text(label,style=androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                        MochiAvatar(look,Modifier.padding(top=10.dp).size(40.dp))
                    }
                }
            }
        }}}
        capture("everyday-study")
        val catLook=AvatarLook(tint=AvatarTint.RICE,decorations=setOf(AvatarTrim.CLOUD,AvatarTrim.BOBBY_PIN,AvatarTrim.STUDS)).toggleDecoration(AvatarTrim.CAT)
        check(catLook.decorations==setOf(AvatarTrim.CAT,AvatarTrim.STUDS))
        check(AvatarLook.decode(catLook.encode())==catLook)
        check(AvatarLook.decode("v4/MIST/SLEEPY/NONE/ROUND/NONE/CAT").petCoat==PetCoat.ORIGINAL)
        check(AvatarTrim.CAT !in catLook.toggleDecoration(AvatarTrim.SNAP_CLIP).decorations)
        val dogLook=AvatarLook(tint=AvatarTint.BLUE,decorations=setOf(AvatarTrim.EARBUDS)).toggleDecoration(AvatarTrim.DOG)
        runOnMainSync {activity.setContent {WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().padding(20.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                androidx.compose.material3.Text("头顶的小伙伴",style=androidx.compose.material3.MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(32.dp))
                val samples=listOf("小猫趴着" to catLook,"小狗趴着" to dogLook,"陪着玩掌机" to catLook.copy(trim=AvatarTrim.HANDHELD),"陪着写手稿" to dogLook.copy(trim=AvatarTrim.MANUSCRIPT))
                for(row in samples.chunked(2)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    for((label,look) in row) Column(Modifier.padding(vertical=16.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                        MochiAvatar(look,Modifier.size(140.dp))
                        androidx.compose.material3.Text(label)
                        MochiAvatar(look,Modifier.padding(top=12.dp).size(44.dp))
                    }
                }
            }
        }}}
        capture("pets-study")
        val petSaved=CompletableFuture<String>()
        runOnMainSync {activity.setContent {WarmTheme {AvatarStudio(catLook.encode(),{}) {petSaved.complete(it)}}}}
        tap("配饰");tap("橘");tap("颜色");tap("雾蓝");tap("配饰")
        capture("pets-color-editor");tap("保存头像")
        val orangeCat=AvatarLook.decode(petSaved.get(4,TimeUnit.SECONDS))
        check(orangeCat.petCoat==PetCoat.ORANGE && orangeCat.tint==AvatarTint.BLUE && AvatarTrim.CAT in orangeCat.decorations)
        check(AvatarLook.decode(orangeCat.encode())==orangeCat)
        runOnMainSync {activity.setContent {WarmTheme {
            Column(Modifier.fillMaxSize().background(Paper).safeDrawingPadding().padding(16.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                androidx.compose.material3.Text("选一身熟悉的毛色",style=androidx.compose.material3.MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                val samples=PetCoat.entries.filter{it!=PetCoat.ORIGINAL}.flatMap {coat->listOf(
                    coat.label+"猫" to AvatarLook(decorations=setOf(AvatarTrim.CAT),petCoat=coat),
                    coat.label+"狗" to AvatarLook(decorations=setOf(AvatarTrim.DOG),petCoat=coat))}
                for(row in samples.chunked(3)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    for((label,look) in row) Column(Modifier.padding(vertical=8.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                        MochiAvatar(look,Modifier.size(85.dp))
                        androidx.compose.material3.Text(label,style=androidx.compose.material3.MaterialTheme.typography.bodyMedium)
                        MochiAvatar(look,Modifier.padding(top=6.dp).size(34.dp))
                    }
                }
            }
        }}}
        val previewDeadline=SystemClock.uptimeMillis()+6000
        do {
            uiAutomation.clearCache()
            if(search(uiAutomation.rootInActiveWindow,"选一身熟悉的毛色")!=null) break
            SystemClock.sleep(100)
        } while(SystemClock.uptimeMillis()<previewDeadline)
        check(search(uiAutomation.rootInActiveWindow,"选一身熟悉的毛色")!=null)
        waitForIdleSync()
        SystemClock.sleep(650)
        capture("pets-colors")
        runBlocking {
            val dao = db.personal()
            val p = Person("test-id", "示例", aliases = listOf("小示"), meetings = listOf("diary/test"))
            dao.save(p)
            dao.setAvatar(p.id, code)
            val changed = requireNotNull(dao.person(p.id))
            check(changed == p.copy(avatar = code))
            val legacy = Person("old", "旧档案")
            check(!legacy.archiveRow().has("avatar"))
            ZipOutputStream(archive.outputStream()).use { writePersonal(it, app.photos, listOf(changed, legacy), emptyList(), emptyList()) }
            dao.remove(changed)
            ZipFile(archive).use { readPersonal(it, dao, app.photos, true, mutableListOf()) }
            check(dao.person(p.id) == changed && dao.person(legacy.id) == legacy)
            app.database.personal().allPeople()
        }
    } finally {
        archive.delete()
        db.close()
        runOnMainSync { activity.finish() }
    }
}
