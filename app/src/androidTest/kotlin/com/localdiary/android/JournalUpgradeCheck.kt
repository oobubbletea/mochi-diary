package com.localdiary.android

import android.app.Instrumentation
import android.content.Context
import org.json.JSONObject
import java.util.UUID

/** Rebuild a real exported schema so new fields cannot leak into upgrade tests. */
internal fun Instrumentation.createHistoricalDatabase(app: DiaryApplication, name: String, version: Int,
    seed: (android.database.sqlite.SQLiteDatabase) -> Unit) {
    val schema = context.assets.open("com.localdiary.android.data.DiaryDatabase/$version.json")
        .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
    app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
        val tables = schema.getJSONArray("entities")
        for (i in 0 until tables.length()) {
            val table = tables.getJSONObject(i)
            fun create(obj: JSONObject) {
                db.execSQL(obj.getString("createSql").replace("\${TABLE_NAME}",table.getString("tableName")))
            }
            create(table)
            val indices = table.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) create(indices.getJSONObject(j))
        }
        seed(db)
        db.version = schema.getInt("version")
    }
}

internal fun Instrumentation.verifyJournalUpgrade(app: DiaryApplication, version: Int = 15) {
    val name = "joy-upgrade-${UUID.randomUUID()}.db"
    val refs = """["sample.jpg"]"""
    try {
        createHistoricalDatabase(app, name, version) { db ->
            if (version >= 13) {
                db.execSQL("INSERT INTO visits(id,day,note,hospital,department,checks,result,reports,reportNames) VALUES('oldvisit',20700,'复查','医院','眼科','[]','已检查','[]','[]')")
            }
            if (version == 27) {
                db.execSQL("INSERT INTO annual_dates(id,name,month,day,style) VALUES('birthday','我的生日',2,30,'lunar-birthday'),('old','第一次见面',5,20,'stars')")
            }
            db.execSQL("INSERT INTO diary_entries(id,epochDay,createdAt,title,markdown) VALUES('d',20700,10,'','回家喝茶')")
            if (version >= 2) db.execSQL("UPDATE diary_entries SET photos=?", arrayOf(refs))
            if (version >= 10) db.execSQL("UPDATE diary_entries SET photoOffsets='[2]'")
            db.execSQL("INSERT INTO thoughts(id,createdAt,zoneId,text) VALUES('t',11,'Asia/Shanghai','好喝')")
            if (version >= 7) db.execSQL("UPDATE thoughts SET isFood=1,shopName='卡旺卡',drinkName='奶茶'")
        }
        val room = app.openDatabase(name)
        try {
            val db = room.openHelper.writableDatabase
            if (version >= 13) kotlinx.coroutines.runBlocking {
                check(room.personal().visit("oldvisit") == com.localdiary.android.data.Visit(
                    "oldvisit",20700,"复查","医院","眼科", result = "已检查"))
            }
            if (version == 27) {
                kotlinx.coroutines.runBlocking {
                    check(room.personal().date("birthday")==AnnualDay(2,30,true).annual())
                    check(room.personal().date("old")==com.localdiary.android.data.AnnualDate("old","第一次见面",5,20,"stars"))
                }
            }
            if (version == 17) kotlinx.coroutines.runBlocking {
                val expected = com.localdiary.android.data.DiaryEntry("d",20700,10,"","回家喝茶",
                    photos = listOf("sample.jpg"), photoOffsets = listOf(2))
                check(room.diaries().find("d") == expected)
                room.keepsakes().save(com.localdiary.android.data.Keepsake("new","wish","升级后的小事"))
                check(room.keepsakes().snapshot().single().id == "new")
            }
            db.query("SELECT markdown,photos,photoOffsets FROM diary_entries WHERE id='d'").use {
                check(it.moveToFirst() && it.getString(0) == "回家喝茶")
                check(it.getString(1) == if (version >= 2) refs else "[]")
                check(it.getString(2) == if (version >= 10) "[2]" else "[]")
            }
            db.query("SELECT text,shopName,drinkName FROM thoughts WHERE id='t'").use {
                check(it.moveToFirst() && it.getString(0) == "好喝")
                if (version >= 7) check(it.getString(1) == "卡旺卡" && it.getString(2) == "奶茶")
            }
        } finally {
            room.close()
        }
    } finally {
        app.deleteDatabase(name)
        app.cacheDir.resolve("$name.lck").delete()
    }
}
