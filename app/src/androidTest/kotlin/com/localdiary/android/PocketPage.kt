package com.localdiary.android

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Local test fixture only. This file is supplied by the gallery build, never picked from user data.
internal fun Instrumentation.checkPocketPage() {
    val page=File(targetContext.cacheDir,"tuanzis.html")
    check(page.length()>10000)
    for (script in listOf(false,true)){
        val ready=CountDownLatch(1)
        lateinit var web:WebView
        val density=targetContext.resources.displayMetrics.density
        val width=(390*density).toInt()
        val height=(834*density).toInt()
        fun layout(){
            web.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            web.layout(0,0,width,height)
        }
        runOnMainSync {
            web=WebView(targetContext)
            web.settings.apply {
                blockNetworkLoads=true
                allowFileAccess=true
                javaScriptEnabled=script
                useWideViewPort=true
            }
            web.webViewClient=object:WebViewClient(){
                override fun onPageFinished(view:WebView,url:String){ready.countDown()}
            }
            layout()
            web.loadUrl(page.toURI().toString())
        }
        check(ready.await(24,TimeUnit.SECONDS))
        repeat(3){
            Thread.sleep(650)
            runOnMainSync{
                layout()
                val bmp=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
                web.draw(Canvas(bmp))
                if(it==2) {
                    val snap=Bitmap.createScaledBitmap(bmp,390,834,true)
                    File(targetContext.cacheDir,"web-$script.png").outputStream().use { stream -> snap.compress(Bitmap.CompressFormat.PNG,100,stream) }
                    snap.recycle()
                }
                bmp.recycle()
            }
        }
        runOnMainSync{ web.destroy() }
    }
}
