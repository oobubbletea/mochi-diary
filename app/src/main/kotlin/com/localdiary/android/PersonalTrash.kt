package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

internal fun JSONObject.personRow()=Person(getString("id"),getString("name"),strings("aliases"),getString("relationship"),
    strings("mentions"),strings("meetings"),if(has("excluded")) strings("excluded") else emptyList(),optString("avatar"),
    if(isNull("birthday")) null else AnnualDay.fromKey(getInt("birthday")).key,
    if(isNull("metDay")) null else getLong("metDay").also { java.time.LocalDate.ofEpochDay(it) },
    if(has("chatAvatars")) strings("chatAvatars").distinct().filter{ChatAvatarKey.read(it)!=null} else emptyList())
internal fun JSONObject.visitRow()=Visit(getString("id"),getLong("day"),getString("note"),getString("hospital"),getString("department"),
    strings("checks"),getString("result"),if(isNull("followUp"))null else getLong("followUp"),strings("reports"),strings("reportNames"),
    selfRecorded = optBoolean("selfRecorded", false),
    temperatureTenths = if (isNull("temperatureTenths")) null else getInt("temperatureTenths").also { require(it in 100..999) },
    diaryKeys = if(has("diaryKeys")) strings("diaryKeys").distinct().onEach {
        require(it.startsWith("diary/") && it.substringAfter('/').isNotBlank())
    } else emptyList(), endDay = if(isNull("endDay")) null else getLong("endDay"),
    ongoing = has("ongoing") && getBoolean("ongoing"),
    daily = if(has("daily")) getJSONArray("daily").visitDays() else emptyList())
internal fun JSONObject.dateRow(): AnnualDate {
    val id = getString("id")
    val style = optString("style","letter")
    val oldLunarBirthday = id == birthdayId && style == "lunar-birthday"
    return AnnualDate(id,getString("name"),getInt("month"),getInt("day"),
        if (oldLunarBirthday) "letter" else style, oldLunarBirthday || (has("lunar") && getBoolean("lunar")))
        .also { it.asAnnualDay() } // Validate both backups and entries in Recently Deleted.
}
internal fun JSONObject.keptRow()=Keepsake(getString("id"),getString("kind"),getString("title"),getString("note"),strings("keys"),strings("photos"),
    getLong("created"),if(isNull("completed"))null else getLong("completed"),if(isNull("day"))null else getLong("day"),
    if(isNull("sourcePhotoKey")) null else getString("sourcePhotoKey"),
    if(getString("kind")=="topic" && !isNull("topicIcon")) getString("topicIcon") else null)

internal val keptLabels=mapOf("wish" to "小事","topic" to "专题","letter" to "信件","favorite" to "收藏","reply" to "回信","cover" to "封面","link" to "前情提要","postcard" to "照片背面")

private fun Keepsake.trashLabel(today: LocalDate): String = when {
    kind != "letter" -> title.ifBlank { note }
    canOpen(today) -> title.ifBlank { "给未来的信" }
    epochDay != null -> LocalDate.ofEpochDay(epochDay).format(fullDateFormat) + " 拆封"
    else -> "给未来的信"
}

// Old versions cached even sealed titles. Derive both display and search text from the delivery date.
internal suspend fun TrashDao.protectLetter(row: DeletedRecord, today: LocalDate): DeletedRecord {
    if (row.kind != keptLabels["letter"]) return row
    val saved = item(row.id)?.takeIf { it.deletedAt == row.deletedAt && it.kind == row.kind }
    val label = saved?.let {
        runCatching {
            val letter = JSONArray(it.payload).getJSONObject(0).keptRow()
            check(letter.kind == "letter")
            letter.trashLabel(today).take(120)
        }.getOrNull()
    }
    return row.copy(preview = label ?: "给未来的信")
}

// The payload holds references, never another copy of the original files.
internal suspend fun DiaryDatabase.recycle(value:Any)=withTransaction {
    suspend fun keep(kind:String,title:String,data:Any,refs:List<String> = emptyList()) {
        trash().keep(RemovedItem(UUID.randomUUID().toString(),kind,title.take(120),refs,System.currentTimeMillis(),data.toString()))
    }
    when(value){
        is Person -> personal().person(value.id)?.let {
            keep("人物",it.name,it.archiveRow());personal().remove(it)
        }
        is Visit -> personal().visit(value.id)?.let {
            keep(if (it.selfRecorded) "身体情况" else "就医",it.healthSummary,it.archiveRow(it.reports),it.reports);personal().remove(it)
        }
        is AnnualDate -> personal().date(value.id)?.let {
            keep("纪念日",it.name,it.archiveRow());personal().remove(it)
        }
        is Keepsake -> keepsakes().find(value.id)?.let { row->
            val group=if(row.kind=="letter")listOf(row)+keepsakes().snapshot().filter{it.kind=="reply"&&it.title==row.id} else listOf(row)
            keep(keptLabels.getValue(row.kind),row.trashLabel(LocalDate.now()),
                JSONArray(group.map{it.archiveRow()}),group.flatMap{it.photos})
            group.forEach{keepsakes().delete(it.id)}
        }
        else -> error("不支持的记录")
    }
    Unit
}

internal suspend fun DiaryDatabase.restorePersonal(row:DeletedRecord):String=withTransaction {
    val item=trash().item(row.id)
    if(item==null || item.deletedAt!=row.deletedAt || item.deletedAt<=System.currentTimeMillis()-retentionMillis)
        return@withTransaction "记录已过期或已恢复"
    val conflict="已有同编号的记录，未覆盖，原件仍在最近删除"
    when(item.kind) {
        "人物" -> JSONObject(item.payload).personRow().let {
            if(personal().person(it.id)!=null)return@withTransaction conflict
            personal().save(it)
        }
        "就医", "身体情况" -> JSONObject(item.payload).visitRow().let {
            if(personal().visit(it.id)!=null)return@withTransaction conflict
            personal().save(it)
        }
        "纪念日" -> JSONObject(item.payload).dateRow().let {
            if(personal().date(it.id)!=null)return@withTransaction conflict
            personal().save(it)
        }
        else -> {
            val rows=JSONArray(item.payload)
            val group=List(rows.length()){rows.getJSONObject(it).keptRow()}
            val single = group.singleOrNull()
            if (single != null && keepsakes().hasMediaBookmark(single)) {
                return@withTransaction "已收藏过这份内容，保留现有收藏"
            }
            if(group.any{keepsakes().find(it.id)!=null})return@withTransaction conflict
            group.forEach{keepsakes().save(it)}
        }
    }
    trash().release(item.id)
    "已恢复"+item.kind
}
