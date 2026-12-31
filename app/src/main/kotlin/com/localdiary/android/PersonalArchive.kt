package com.localdiary.android

import com.localdiary.android.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal fun Person.archiveRow() = JSONObject().put("id",id).put("name",name).put("aliases",JSONArray(aliases))
    .put("relationship",relationship).put("mentions",JSONArray(mentions)).put("meetings",JSONArray(meetings))
    .also { if (excluded.isNotEmpty()) it.put("excluded",JSONArray(excluded)) }
    .also { if (avatar.isNotEmpty()) it.put("avatar", avatar) }
    .also { if (chatAvatars.isNotEmpty()) it.put("chatAvatars",JSONArray(chatAvatars)) }
    .also { if (birthday!=null) it.put("birthday",birthday) }
    .also { if (metDay!=null) it.put("metDay",metDay) }

internal fun Visit.archiveRow(paths: List<String>) = JSONObject().put("id",id).put("day",day).put("note",note)
    .put("hospital",hospital).put("department",department).put("checks",JSONArray(checks)).put("result",result)
    .put("followUp",followUp).put("reports",JSONArray(paths)).put("reportNames",JSONArray(reportNames))
    .apply {
        // Omit new defaults so old hospital records keep their backup fingerprints.
        if (selfRecorded) put("selfRecorded", true)
        temperatureTenths?.let { put("temperatureTenths", it) }
        if (diaryKeys.isNotEmpty()) put("diaryKeys",JSONArray(diaryKeys))
        endDay?.let { put("endDay",it) }
        if(ongoing) put("ongoing",true)
        if(daily.isNotEmpty()) put("daily",daily.dailyJson())
    }

internal fun AnnualDate.archiveRow() = JSONObject().put("id",id).put("name",name).put("month",month).put("day",day)
    .apply {
        if (style != "letter") put("style",style)
        if (lunar) put("lunar",true)
    }

internal fun writePersonal(zip: ZipOutputStream, photos: LocalPhotos, people: List<Person>, visits: List<Visit>, dates: List<AnnualDate>) {
    val rows = visits.mapIndexed { i,v ->
        v.archiveRow(v.reports.mapIndexed { j,ref ->
            val path="reports/"+i+"-"+j
            zip.attachment(path,photos.backupOriginal(ref))
            path
        })
    }
    zip.part("personal.json") { out -> out.write(JSONObject().put("people",JSONArray(people.map {it.archiveRow()}))
        .put("visits",JSONArray(rows)).put("annualDates",JSONArray(dates.map { it.archiveRow() })).toString().toByteArray(Charsets.UTF_8)) }
}

internal data class PersonalCount(val people: Int=0,val visits: Int=0,val skipped: Int=0,val dates: Int=0)

// A prior "keep both" copy can now be a separate profile, visit or anniversary
// in the same backup. Reserve IDs per table before allocating any new copies.
private fun JSONArray.personalIds(): Set<String> = buildSet {
    for (i in 0 until length()) {
        val id = getJSONObject(i).getString("id")
        require(id.isNotBlank() && add(id))
    }
}

internal suspend fun readPersonal(zip: ZipFile, dao: PersonalDao, photos: LocalPhotos, restore: Boolean,
    copied: MutableList<String>,plan:RestorePlan=RestorePlan(zip,photos,restore,emptyMap(),mutableListOf(),mutableSetOf())): PersonalCount {
    if(zip.getEntry("personal.json")==null) return PersonalCount()
    val doc = JSONObject(zip.document("personal.json"))
    var people=0
    var visits=0
    var skipped=0
    for (kind in listOf("people","visits")) {
        val rows=doc.getJSONArray(kind)
        val reserved = rows.personalIds()
        for(i in 0 until rows.length()) {
            val r=rows.getJSONObject(i)
            val id=r.getString("id")
            if(kind=="people") {
                val person=r.personRow()
                require(person.name.isNotBlank())
                val current=dao.person(id)
                fun Person.revision()=versionOf(copy(id=id).archiveRow().toString())
                fun Person.label()=(listOfNotNull(name,relationship,birthday?.let{birthdayText(it)},metDay?.let{LocalDate.ofEpochDay(it).format(fullDateFormat)})+aliases+"${mentions.size} 次提到 · ${meetings.size} 次见面").filter(String::isNotBlank).joinToString(" · ")
                fun Person.remapped()=copy(mentions=mentions.map(plan::link),meetings=meetings.map(plan::link),excluded=excluded.map(plan::link))
                val mapped=person.remapped()
                if(mapped!=person) {
                    val combined=person.copy(
                        mentions=(person.mentions+mapped.mentions).distinct(),meetings=(person.meetings+mapped.meetings).distinct(),
                        excluded=(person.excluded+mapped.excluded).distinct())
                    if(current==mapped || current==combined){skipped++;continue}
                    if(current==person){
                        if(restore)dao.save(combined)
                        people++
                        continue
                    }
                }
                val dest=plan.target("person/$id",id,"人物 · 姓名、头像或关联",current?.revision(),person.revision(),
                    current?.label().orEmpty(),person.label(),reservedIds=reserved){other->
                    dao.person(other)?.let{if(it.copy(id=id)==mapped)person.revision() else it.revision()}
                }
                if(dest==null)continue
                if(restore)dao.save(mapped.copy(id=dest))
                people++
            } else {
                val source=r.visitRow()
                val v=source.copy(diaryKeys=source.diaryKeys.map(plan::link).distinct())
                require(v.reports.size==v.reportNames.size)
                val day=LocalDate.ofEpochDay(v.day)
                v.followUp?.let(LocalDate::ofEpochDay)
                for(path in v.reports)require(path.startsWith("reports/") && (zip.getEntry(path)?.size?:0)>0){"检查报告缺失"}
                val old=dao.visit(id)
                fun Visit.revision()=versionOf(copy(id=id).archiveRow(reports.map(plan::local)).toString())
                fun Visit.label()=listOf(healthDateLabel(this.day,endDay,ongoing),if(selfRecorded) "身体情况" else "就医",temperatureLabel.orEmpty(),note,hospital,department,checks.joinToString(),result,
                    followUp?.let{LocalDate.ofEpochDay(it).toString()}.orEmpty(),reportNames.joinToString()).filter(String::isNotBlank).joinToString(" · ").take(240)
                // If only the linked diary was duplicated, keep both backlinks on
                // the unchanged visit. Replaying this backup must not add copies.
                if(old!=null && source!=v) {
                    val combined=source.copy(diaryKeys=(source.diaryKeys+v.diaryKeys).distinct())
                    fun Visit.remoteRevision()=versionOf(archiveRow(reports.map(plan::incoming)).toString())
                    if(old.revision()==combined.remoteRevision()) { skipped++;continue }
                    if(old.revision()==source.remoteRevision()) {
                        if(restore) dao.save(old.copy(diaryKeys=combined.diaryKeys))
                        visits++;continue
                    }
                }
                val dest=if(old==null)id else plan.target("visit/$id",id,"健康记录 · 详情或附件",old.revision(),
                    versionOf(v.archiveRow(v.reports.map(plan::incoming)).toString()),old.label(),v.label(),day,
                    reservedIds=reserved){dao.visit(it)?.revision()}?:continue
                if(restore){
                    val refs=v.reports.map{path->zip.getInputStream(zip.getEntry(path)).use(photos::importOriginal).also(copied::add)}
                    dao.save(v.copy(id=dest,reports=refs))
                    if(old!=null && dest==id)plan.retired+=old.reports
                }
                visits++
            }
        }
    }
    var dates = 0
    val annual = if (doc.has("annualDates")) doc.getJSONArray("annualDates") else JSONArray()
    val reservedDates = annual.personalIds()
    for (i in 0 until annual.length()) {
        val row = annual.getJSONObject(i)
        val date = row.dateRow()
        require(date.name.isNotBlank())
        val old=dao.date(date.id)
        fun AnnualDate.revision()=versionOf(copy(id=date.id).archiveRow().toString())
        fun AnnualDate.label()="$name · ${asAnnualDay().label}" +
            if (id==birthdayId) "" else " · ${AnniversaryStyle.fromKey(style).label}"
        val dest=plan.target("date/"+date.id,date.id,"纪念日 · 名称、日期或图标",old?.revision(),date.revision(),
            old?.label().orEmpty(),date.label(),allowCopy=date.id!=birthdayId,
            reservedIds=reservedDates){dao.date(it)?.revision()}?:continue
        if (restore) dao.save(date.copy(id=dest))
        dates++
    }
    return PersonalCount(people,visits,skipped,dates)
}

