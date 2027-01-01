package com.localdiary.android

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.localdiary.android.data.Thought
import org.json.JSONObject
import java.io.File
import java.time.LocalDate


internal fun Instrumentation.verifyComposerSpace() {
    val app=targetContext.applicationContext as DiaryApplication
    val prefs=app.photos.draftPreferences
    val keys=listOf("quick","composer-space-check","chats/composer-space-check")
    val before=keys.associateWith {prefs.getString(it,null)}
    var activity:MainActivity?=null
    fun find(n:Node?,label:String):Node? {
        if(n==null)return null
        if(n.text?.toString()==label || n.contentDescription?.toString()==label)return n
        for(i in 0 until n.childCount)find(n.getChild(i),label)?.let{return it}
        return null
    }
    fun node(label:String):Node {
        repeat(40) {
            uiAutomation.clearCache()
            find(uiAutomation.rootInActiveWindow,label)?.let{return it}
            SystemClock.sleep(100)
        }
        error("Missing $label")
    }
    fun tap(label:String) {
        var n:Node?=node(label)
        while(n!=null) {if(n.isClickable && n.performAction(Node.ACTION_CLICK)){SystemClock.sleep(350);return};n=n.parent}
        error("Cannot click $label")
    }
    fun capture(label:String) {
        SystemClock.sleep(450)
        uiAutomation.takeScreenshot()!!.let {b->File(app.cacheDir,"composer-$label.png").outputStream().use {b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
    }
    try {
        prefs.edit().putString("quick",JSONObject().put("body","").put("manualPlace",true).put("lat",22.6).put("lon",114.0).put("place","深圳湾公园").toString()).commit()
        activity=startActivitySync(Intent(targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val screen=activity!!
        runOnMainSync {screen.setContent {WarmTheme {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) { RecordEditor("composer-space-check",true,"",emptyList(),LocalDate.now(),app.photos,false,{},onSave={_,_,_,_,_,_,_,_->},onDelete=null) }
        }}}
        tap("照片与视频");node("最近项目");capture("photos")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        tap("音频与录音");node("选择音频文件");node("录音");capture("sounds")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        runOnMainSync {screen.setContent {WarmTheme {
            QuickThoughtComposer(app.maps,emptyList(),app.photos,false,null,918,null,{}, {_,_,_,_,_,_,_->},{})
        }}}
        val hint=targetContext.getString(R.string.quick_thought)
        tap(hint)
        fun editable(n:Node?):Node? { if(n==null)return null; if(n.isEditable)return n; for(i in 0 until n.childCount) editable(n.getChild(i))?.let{return it};return null }
        check(editable(uiAutomation.rootInActiveWindow)!!.performAction(Node.ACTION_SET_TEXT,Bundle().apply {putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
            (1..16).joinToString("\n") {"第${it}行，今天想记下的一点小事。"})}))
        SystemClock.sleep(800)
        val bounds=Rect().also {node(hint).getBoundsInScreen(it)}
        check(bounds.height()>targetContext.resources.displayMetrics.density*120) {"Writing viewport too short: $bounds"}
        node(targetContext.getString(R.string.add_photo))
        capture("writing")
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        runOnMainSync {screen.setContent {WarmTheme {
            MomentPicker(listOf(Thought("preview",System.currentTimeMillis(),"Asia/Shanghai",(1..15).joinToString("\n"){"第${it}行，一条比较长的碎碎念。"})),app.photos,{},emptyMap(),{}, insert={_,_,_->})
        }}}
        capture("picker")
    } finally {
        activity?.let {runOnMainSync{it.finish()}}
        SystemClock.sleep(200)
        prefs.edit().apply {before.forEach {(key,value)->if(value==null)remove(key)else putString(key,value)}}.commit()
    }
}
