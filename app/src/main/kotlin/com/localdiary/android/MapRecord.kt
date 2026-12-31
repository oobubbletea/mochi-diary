package com.localdiary.android

import com.localdiary.android.data.DiaryEntry
import com.localdiary.android.data.Thought
import java.time.LocalDate

internal enum class MapKind(val label: String) {
    Diary("日记"), Thought("碎碎念"), Food("吃喝");
    val color:Int get() = when(appearance) {
        Appearance.COLOR -> listOf(0xff884a39,0xff526d68,0xff8b662f)
        Appearance.MONO -> listOf(0xff353535,0xff626262,0xff797979)
        Appearance.LILAC -> listOf(0xff635880,0xff736887,0xff946982)
        Appearance.TEA -> listOf(0xff396858,0xff688058,0xff806842)
        Appearance.SOFT -> listOf(0xff506d80,0xff51756b,0xff906c70)
    }[ordinal].toInt()
    val isJournal get() = this == Diary || this == Thought
    val icon get() = when (this) {
        Diary -> JournalIcons.Diary
        Thought -> JournalIcons.Thoughts
        Food -> JournalIcons.Cup
    }
}

internal data class MapRecord(
    val id: String, val kind: MapKind, val point: Place, val date: LocalDate, val createdAt: Long,
    val title: String, val note: String, val photos: List<String>, val placeGroup: String?,
) {
    val key get() = "${kind.name}/$id"
}

internal fun lastPlaceRecord(records: List<MapRecord>, today: LocalDate): MapRecord? {
    val order = compareBy<MapRecord> { it.date }.thenBy { it.createdAt }.thenBy { it.key }
    return records.filter { it.date < today }.maxWithOrNull(order)
        ?: records.filter { it.date == today }.maxWithOrNull(order)
}

internal fun DiaryEntry.mapRecord(): MapRecord? {
    val point = Place(latitude ?: return null, longitude ?: return null, placeName.orEmpty())
    val visible = markdown.diaryPreview()
    val heading = title.ifBlank { visible.lineSequence().firstOrNull { it.isNotBlank() } ?: "日记" }
    return MapRecord(id, MapKind.Diary, point, LocalDate.ofEpochDay(epochDay), createdAt, heading, visible, photos, placeGroup)
}

internal fun Thought.mapRecord(): MapRecord? {
    val point = Place(latitude ?: return null, longitude ?: return null, placeName.orEmpty())
    val kind = if (isFood) MapKind.Food else MapKind.Thought
    val drink=foodDetails.drinkName.ifBlank {
        if(isFood && foodDetails.recordedKind==com.localdiary.android.data.FoodKind.Drink && foodDetails.typeOfDrink!=DrinkType.Other) foodDetails.typeOfDrink.label else ""
    }
    val names = listOf(foodDetails.shopName, drink).filter { it.isNotBlank() }.joinToString(" · ")
    val heading = names.takeIf { isFood && it.isNotBlank() }
        ?: text.lineSequence().firstOrNull { it.isNotBlank() } ?: kind.label
    return MapRecord(id, kind, point, thoughtTime(this).toLocalDate(), createdAt, heading, text, photos, placeGroup)
}
