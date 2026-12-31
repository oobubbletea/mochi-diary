package com.localdiary.android

import com.localdiary.android.data.DrinkSugar
import com.localdiary.android.data.DrinkTemperature
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.Person
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

internal fun verifyMomentDrafts() {
    val key = freshMomentKey(RecordKind.Food).removePrefix("moment/")
    fun allowed(order: FoodDetails, note: String = "", photos: List<String> = emptyList(),
                people: List<String> = emptyList(), place: Place? = null) =
        order.canSaveFood(key, note, photos, people, place)
    val meal = FoodDetails(FoodKind.Meal)
    val drink = FoodDetails(FoodKind.Drink)
    check(!allowed(meal) && !allowed(drink))
    check(!allowed(meal.copy(shopName = " ", drinkName = "拿铁", drinkTemperature = DrinkTemperature.Hot), "  "))
    check(allowed(meal, photos = listOf("image")) && allowed(meal, "午饭"))
    check(allowed(meal, people = listOf("friend")) && allowed(meal, place = Place(22.5, 114.0)))
    check(allowed(meal.copy(shopName = "小面馆")))
    check(allowed(drink.copy(drinkName = "拿铁")) && allowed(drink.copy(nextOrder = "换燕麦奶")))
    check(allowed(drink.copy(drinkCategory = DrinkType.Coffee.name)))
    check(allowed(drink.copy(drinkTemperature = DrinkTemperature.Hot)) && allowed(drink.copy(drinkSugar = DrinkSugar.None)))
    check(meal.canSaveFood("existing", "", emptyList(), emptyList(), null))

    val written = LocalDate.of(2026, 12, 31).atTime(23, 57).atZone(ZoneId.systemDefault())
    val later = written.plusMinutes(6)
    val draft = JSONObject().put("body", "跨年的烟花").put("updatedAt", written.toInstant().toEpochMilli())
    fun listedDay() = draftSummaries(mapOf("quick/test" to draft.toString()), emptyMap()).single().day
    check(JSONObject().quickDraftStart(later) == null)
    check(draft.quickDraftStart(written.plusMinutes(1)) == null)
    check(draft.quickDraftStart(later) == written && listedDay() == written.toLocalDate())
    val chosen = written.minusDays(4)
    draft.put("start", chosen.toString())
    check(draft.quickDraftStart(later) == chosen && listedDay() == chosen.toLocalDate())
    draft.put("manualTime", later.toString())
    check(listedDay() == later.toLocalDate())
    verifyEditorPeople()
}

private fun verifyEditorPeople() {
    val first = Person("first", "林禾", aliases = listOf("小禾", "阿林"))
    val second = Person("second", "禾", aliases = listOf("阿林"))
    val names = PersonNameMatcher(listOf(first, second))
    val diary = "diary/story"
    check(names.editorMatches(diary, "遇见林禾") == setOf(first.id))
    check(names.editorMatches(diary, "遇见朋友").isEmpty())
    check(names.editorMatches(diary, "遇见阿林").isEmpty())
    check(names.editorMatches("thought/quick/test", "小禾说早安") == setOf(first.id))
    check(names.editorMatches("food/lunch", "小禾面馆").isEmpty())

    val speaker = ChatMember(first.id, "旧称呼")
    val silent = ChatMember(second.id, second.name)
    val conversation = DiaryPhotoLayout(listOf(""), emptyList()).writeConversation(
        0, 0, 0, UUID.randomUUID().toString(), listOf(ChatLine(false, "今天见", speaker)),
        members = listOf(speaker, silent))
    val present = names.editorMatches(diary, conversation.body)
    check(present == setOf(first.id))
    check(!first.copy(excluded = listOf(diary)).linkedInEditor(diary, present))
    check(first.copy(mentions = listOf(diary)).linkedInEditor(diary, emptySet()))
    val met = first.copy(meetings = listOf(diary, "food/lunch"))
    check(!met.linkedInEditor(diary, present) && met.linkedInEditor("food/lunch", emptySet()))
    check(!first.linkedInEditor("food/lunch", present))

    val changes = PeopleChanges()
    changes.select(first.id, false, first.linkedInEditor(diary, present))
    check(changes.removed == listOf(first.id) && changes.added.isEmpty())
    changes.select(first.id, true, first.linkedInEditor(diary, emptySet()))
    check(changes.added == listOf(first.id) && changes.removed.isEmpty())
}
