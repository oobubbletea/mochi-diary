package com.localdiary.android

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal data class BackupHealth(val records:Int,val attachments:Int,val versions:Int,val full:Boolean,
    val missingDraftMedia:Int=0, val inventory:Map<String,Int> = emptyMap(), val unreadableDrafts:Int=0) {
    fun describe(): String {
        val kind = when {
            missingDraftMedia > 0 || unreadableDrafts > 0 -> "部分备份"
            full -> "完整备份"
            else -> "记录包"
        }
        val contents = inventory.filterValues { it > 0 }.entries
            .joinToString(" · ") { (label, count) -> "$label $count" }
        return listOfNotNull(
            "$kind · 校验通过",
            contents.ifEmpty { "记录 $records" },
            "附件 $attachments · 历史版本 $versions",
            if (unreadableDrafts > 0) "导出时跳过 $unreadableDrafts 份无法读取的草稿" else null,
            if (missingDraftMedia > 0) "导出时缺少 $missingDraftMedia 个草稿附件" else null
        ).joinToString("\n")
    }
}

private inline fun requireBackup(condition: Boolean, message: () -> String) {
    if (!condition) throw BackupFormatProblem(message())
}

// Verify the actual bytes, even for records which a merge preview would skip.
internal suspend fun inspectBackup(file:File):BackupHealth=withContext(Dispatchers.IO){
    ZipFile(file).use { zip->
        requireBackup(zip.getEntry("journal.json")!=null){"请选择日记 App 导出的备份 ZIP"}
        val names=hashSetOf<String>()
        val bytes=ByteArray(65536)
        val crc=CRC32()
        for(item in zip.entries().asSequence()){
            ensureActive()
            requireBackup(names.add(item.name)){"备份含重复文件"}
            if(item.isDirectory)continue
            requireBackup(item.size>=0L && item.size<=file.length().coerceAtMost(Long.MAX_VALUE/2000)*2000){"压缩包条目异常"}
            crc.reset()
            var count=0L
            zip.getInputStream(item).use{input->
                while(true) {
                    ensureActive()
                    val n=input.read(bytes)
                    if(n<0)break
                    crc.update(bytes,0,n)
                    count+=n
                    requireBackup(count<=item.size){"文件长度异常"}
                }
            }
            requireBackup(count==item.size && crc.value==item.crc){"文件损坏，请重新备份"}
        }
        val root=JSONObject(zip.document("journal.json"))
        requireBackup(root.optString("format")=="localdiary" && root.optInt("version")==1){"不是可恢复的日记备份"}
        val records=root.getJSONArray("records")
        // Count the file itself, not the merge preview (which excludes existing entries).
        val inventory = linkedMapOf("日记" to 0, "碎碎念" to 0, "吃喝" to 0)
        val seen=hashSetOf<String>()
        fun attachment(path:String,prefix:String){
            val entry=zip.getEntry(path)
            requireBackup(path.startsWith(prefix) && entry!=null && !entry.isDirectory && entry.size>0){"附件缺失或为空"}
            seen.add(path)
        }
        var versions=0
        for(i in 0 until records.length()){
            val row=records.getJSONObject(i)
            val label = when(row.getString("type")) {
                "diary" -> "日记"
                "thought" -> "碎碎念"
                "food" -> "吃喝"
                else -> throw BackupFormatProblem("不支持的记录类型")
            }
            inventory[label] = inventory.getValue(label) + 1
            val body=row.getString("body")
            requireBackup(body.startsWith(row.getString("type")+"/") && body.endsWith(".md") &&
                zip.getEntry(body)?.isDirectory==false){"日记正文缺失"}
            val paths=row.strings("photos")
            paths.forEach{attachment(it,"photos/")}
            if(row.optBoolean("linkedPhotos")) archiveLayout(zip.document(body),paths,row.photoOffsets())
            row.optJSONArray("history")?.let{past->
                versions+=past.length()
                for(j in 0 until past.length())past.getJSONObject(j).strings("photos").forEach{attachment(it,"photos/")}
            }
        }
        val sections=listOf("personal.json","keepsakes.json","drafts.json","reading.json")
        if(root.optBoolean("complete"))requireBackup(sections.all{it in names}){"完整备份缺少部分数据"}
        if("personal.json" in names){
            val personal=JSONObject(zip.document("personal.json"))
            val visits=personal.getJSONArray("visits")
            inventory["人物"] = personal.getJSONArray("people").length()
            inventory["健康记录"] = visits.length()
            inventory["生日与纪念日"] = personal.optJSONArray("annualDates")?.length() ?: 0
            for(i in 0 until visits.length())visits.getJSONObject(i).strings("reports").forEach {attachment(it,"reports/")}
        }
        if("keepsakes.json" in names){
            val items=JSONObject(zip.document("keepsakes.json")).getJSONArray("items")
            inventory["收藏与专题等"] = items.length()
            for(i in 0 until items.length())items.getJSONObject(i).strings("photos").forEach {attachment(it,"keepsakes/photos/")}
        }
        if("drafts.json" in names){
            val groups=JSONObject(zip.document("drafts.json"))
            inventory["草稿"] = groups.length()
            for(key in groups.keys())for(part in listOf("body","chat")){
                val body=groups.getJSONObject(key).optJSONObject(part)?:continue
                if (part == "body" && body.has("photos")) body.checkDraftMedia(key)
                if(body.has("photos"))body.strings("photos").forEach{attachment(it,"draft-media/")}
            }
        }
        if("reading.json" in names) {
            val settings = JSONObject(zip.document("reading.json"))
            inventory["店铺图案"] = settings.optJSONObject("drinkArt")?.length() ?: 0
            inventory["城市邮戳"] = settings.optJSONObject("cityArt")?.length() ?: 0
        }
        val missing = root.optInt("missingDraftMedia", 0)
        requireBackup(missing >= 0) { "草稿附件数量异常" }
        val unreadable = root.optInt("unreadableDrafts", 0)
        requireBackup(unreadable >= 0) { "草稿数量异常" }
        val full = missing == 0 && unreadable == 0 && root.optBoolean("complete", sections.take(3).all { it in names })
        BackupHealth(records.length(), seen.size, versions, full, missing, inventory, unreadable)
    }
}

@Composable internal fun BackupReminder(history:SharedPreferences) {
    var enabled by remember{mutableStateOf(history.getBoolean("quietReminder",true))}
    fun toggle(next:Boolean) {
        enabled=next
        history.edit().putBoolean("quietReminder",next).apply()
    }
    PanelOption("待备份提醒","只在「我的」显示，不发通知",JournalIcons.Clock,
        trailing={JournalToggle(enabled,::toggle)})
}

@Composable internal fun ProfileBackup(open:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val history=remember{app.getSharedPreferences("backup-history",0)}
    val enabled=history.getBoolean("quietReminder",true)
    val session = backupSession()
    val verifying by remember(session) { derivedStateOf { session.progress?.verifying } }
    val detail = when (verifying) {
        true -> "正在回读校验"
        false -> "正在备份"
        null -> {
            // An export can finish after the user has returned to this page.
            val count = if (enabled) pendingBackup(app, history, session.lastExport).total else 0
            if (count > 0) "$count 项待备份" else ""
        }
    }
    SettingRow("备份与恢复",detail,symbol=JournalIcons.Folder,click=open)
}
