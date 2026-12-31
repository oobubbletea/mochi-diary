package com.localdiary.android

import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.localdiary.android.data.LocalPhotos
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

// Generate a silent PCM sample locally. No recorder or audio permission needed.
internal fun silentPhotoSample(rate:Int)=ByteBuffer.allocate(64044).order(ByteOrder.LITTLE_ENDIAN)
    .put("RIFF".toByteArray()).putInt(64036).put("WAVEfmt ".toByteArray())
    .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
    .put("data".toByteArray()).putInt(64000).array()

internal fun Instrumentation.verifyPhotoSoundRefresh() {
    check(targetContext.packageName.endsWith(".daycheck"))
    val screen=startActivitySync(Intent(targetContext,HealthDataNoticeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as HealthDataNoticeActivity
    val dir=File(targetContext.cacheDir,"photo-sound-"+UUID.randomUUID())
    val photos=LocalPhotos(object:ContextWrapper(targetContext) {
        override fun getFilesDir()=dir
        override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences(dir.name,mode)
    })
    val owner=object:LifecycleOwner {
        override val lifecycle:LifecycleRegistry by lazy { LifecycleRegistry(this) }
    }
    // All samples are zero. Never request playback of an available recording.
    fun silence(rate:Int)=silentPhotoSample(rate)
    fun root(view:View):RootForTest? {
        if(view is RootForTest)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)root(view.getChildAt(i))?.let{return it}
        return null
    }
    fun node(label:String)=root(screen.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(true)?.firstOrNull {
        label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
            it.config.getOrNull(SemanticsProperties.Text)?.any { text->text.text==label }==true
    }
    fun await(label:String,condition:()->Boolean) {
        repeat(200) {
            var result:Result<Boolean>?=null
            runOnMainSync { result=runCatching(condition) }
            if(checkNotNull(result).getOrThrow())return
            SystemClock.sleep(50)
        }
        error("Photo sound control missing: $label")
    }
    fun tap(label:String)=await(label) {
        node(label)?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke()==true
    }
    fun ready(ms:Long)=await(mediaTime(ms)) {
        val play=node("播放")
        play!=null && SemanticsProperties.Disabled !in play.config && node(mediaTime(ms))!=null &&
            node("暂停")==null && node("重新检查")==null
    }
    fun unavailable()=await("重新检查") {
        node("重新检查")!=null && node("播放")==null && node("暂停")==null
    }
    fun background() {
        runOnMainSync { owner.lifecycle.currentState=Lifecycle.State.CREATED }
        await("background") { node("播放")==null && node("重新检查")==null && node("暂停")==null }
    }
    fun resume()=runOnMainSync { owner.lifecycle.currentState=Lifecycle.State.RESUMED }
    try {
        val first=UUID.randomUUID().toString()
        val second=photos.importOriginal(silence(16000).inputStream())
        val file=photos.original(first)
        val ref=mutableStateOf(first)
        runOnMainSync {
            owner.lifecycle.currentState=Lifecycle.State.RESUMED
            screen.setContent { WarmTheme {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    PhotoSound(photos,ref.value,autoPlay=true)
                }
            } }
        }
        unavailable()
        file.writeBytes(silence(8000))
        tap("重新检查")
        ready(4000)
        runOnMainSync { ref.value=second }
        ready(2000)
        runOnMainSync { ref.value="draft:invalid" }
        unavailable()
        runOnMainSync { ref.value=first }
        ready(4000)

        // A replaced path with the same size and timestamp must invalidate
        // the prepared descriptor. This tap must be rejected before start().
        val swapped=File(dir,"replacement")
        swapped.writeBytes(silence(16000))
        check(swapped.length()==file.length() && swapped.setLastModified(file.lastModified()))
        check(swapped.renameTo(file))
        tap("播放")
        unavailable()
        tap("重新检查")
        ready(2000)
        background()
        check(file.delete())
        resume()
        unavailable()
        background()
        file.writeBytes(silence(8000))
        resume()
        ready(4000)
        check(file.delete())
        tap("播放")
        unavailable()
    } finally {
        runOnMainSync {
            owner.lifecycle.currentState=Lifecycle.State.DESTROYED
            screen.finish()
        }
        targetContext.deleteSharedPreferences(dir.name)
        dir.deleteRecursively()
    }
}
