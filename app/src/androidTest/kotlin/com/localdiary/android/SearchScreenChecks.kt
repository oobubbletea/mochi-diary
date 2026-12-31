package com.localdiary.android

import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.SystemClock
import java.io.File

/** Isolated test fixtures only. Never capture a different foreground app. */
internal fun Instrumentation.captureSearchScreen(name: String) {
    waitForIdleSync()
    SystemClock.sleep(400)
    uiAutomation.clearCache()
    check(uiAutomation.rootInActiveWindow?.packageName?.toString() == targetContext.packageName)
    val bitmap = checkNotNull(uiAutomation.takeScreenshot())
    try {
        File(targetContext.cacheDir,"search-$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
        }
    } finally { bitmap.recycle() }
}
