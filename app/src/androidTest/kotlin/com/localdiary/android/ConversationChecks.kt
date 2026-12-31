package com.localdiary.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.util.UUID

internal fun syntheticChatScreenshot(): Bitmap {
    val bitmap = Bitmap.createBitmap(720,960,Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(237,237,237))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=34f }
    fun bubble(mine: Boolean,top: Int,vararg lines: String) {
        val width = lines.maxOf { paint.measureText(it) } + 40
        val left = if (mine) 620-width else 100f
        paint.color = if (mine) Color.rgb(149,236,105) else Color.WHITE
        canvas.drawRoundRect(left,top.toFloat(),left+width,top+20f+lines.size*46,12f,12f,paint)
        paint.color = Color.BLACK
        lines.forEachIndexed { index,text -> canvas.drawText(text,left+20,top+43f+46*index,paint) }
    }
    paint.color=Color.GRAY
    canvas.drawText("14:32",315f,135f,paint)
    bubble(false,180,"公园见面")
    bubble(true,320,"我刚到车站","马上过来")
    bubble(true,490,"天气很好")
    return bitmap
}

internal suspend fun checkScreenshotConversation(assets: android.content.res.AssetManager) {
    val bitmap=syntheticChatScreenshot()
    val expected=listOf(ChatLine(false,"公园见面"),ChatLine(true,"我刚到车站马上过来"),ChatLine(true,"天气很好"))
    val messages=try { recognizeChatScreenshot(bitmap, assets) } finally { bitmap.recycle() }
    check(messages==expected) { "Synthetic chat OCR: "+messages }
    val base=DiaryPhotoLayout.from("前后",listOf("pic"),listOf(1))
    val id=UUID.randomUUID().toString()
    val inserted=base.writeConversation(1,0,0,id,messages)
    val copy=DiaryPhotoLayout.from(inserted.body,inserted.photos,inserted.offsets)
    val chat=copy.pieces().filterIsInstance<DiaryPiece.Conversation>().single()
    check(chat.messages==expected && chat.run==1 && chat.partnerName.isEmpty())
    check(chat.scene.isEmpty() && copy.body.diaryPreview().contains("我：天气很好"))
    val withScene = copy.writeConversation(chat.run, chat.start, chat.end, id, messages, scene = " 公园\n长椅 ")
    val atPark = withScene.pieces().filterIsInstance<DiaryPiece.Conversation>().single()
    check(atPark.scene == "公园 长椅" && atPark.messages == expected && atPark.scene in withScene.body.diaryPreview())
    check(withScene.writeConversation(atPark.run, atPark.start, atPark.end, id, messages) == copy)
    val name = "阿夏：🌙"
    val updated=copy.writeConversation(chat.run,chat.start,chat.end,id,listOf(ChatLine(false,"第一行\n我：只是原话")),name)
    val edited=updated.pieces().filterIsInstance<DiaryPiece.Conversation>().single()
    check(edited.messages.single()==ChatLine(false,"第一行\n我：只是原话"))
    check(edited.partnerName == name && name in updated.body.diaryPreview())
    val cleared = updated.writeConversation(edited.run, edited.start, edited.end, id, edited.messages, "")
    check(cleared.pieces().filterIsInstance<DiaryPiece.Conversation>().single().partnerName.isEmpty())
    check(updated.writeConversation(edited.run,edited.start,edited.end,id,emptyList())==base)
}
