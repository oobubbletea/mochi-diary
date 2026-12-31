package com.localdiary.android

import androidx.room.withTransaction
import com.localdiary.android.data.*
import java.time.LocalDate
import java.time.ZoneId

/** Opt-in emulator fixtures. Existing entries, including edited samples, are never overwritten. */
internal suspend fun addPersonalPreviewSamples(db: DiaryDatabase) = db.withTransaction {
    check(android.os.Build.FINGERPRINT.contains("generic") || android.os.Build.MODEL.contains("sdk_gphone"))
    val prefix="demo-202612-personal-"
    val stories=listOf(
        "收摊前赶到花市，小禾已经替我挑好了一把洋桔梗。回家才发现，我们俩挑的都是快要开、又还差一点的那种。",
        "今天翻到阿岚去年寄来的明信片，背面只有一句「这里的风很大」。盯着那几个字看了一会儿，竟然想起来她写字时总爱把纸转斜。",
        "下雨的下午，和林禾躲进街角书店，各挑了一本书，约好读完再交换。",
        "阿岚带了半盒橘子来。我们坐在台阶上分着吃，她挑来挑去，把最甜的那个塞给了我。")
    val dao=db.personal()
    val days=listOf(6,5,3,1)
    for ((i,body) in stories.withIndex()) {
        val day=LocalDate.of(2026,12,days[i])
        val id=prefix+(i+1)
        if(db.diaries().find(id)==null) db.diaries().save(DiaryEntry(id,day.toEpochDay(),
            day.atTime(9+i,20).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),"",body))
    }
    val people=listOf(
        Person(prefix+"he","林禾",listOf("小禾"),"朋友",meetings=listOf("diary/"+prefix+"3")),
        Person(prefix+"lan","阿岚",relationship="老同学",mentions=listOf("diary/"+prefix+"2")))
    for (p in people) if(dao.person(p.id)==null) dao.save(p)
}

