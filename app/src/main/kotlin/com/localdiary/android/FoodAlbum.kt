package com.localdiary.android

import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.Thought

internal fun foodListText(record: Thought): Pair<String,String> {
    val details = record.foodDetails
    val drink = details.recordedKind == FoodKind.Drink
    val shop = details.shopName.trim()
    val category = details.typeOfDrink.takeIf { it != DrinkType.Other }?.label
    val heading = if (drink) details.drinkName.trim().ifBlank { category ?: shop.ifBlank { "饮品记录" } }
        else shop.ifBlank { record.text.trim().ifBlank { if (details.foodKind == FoodKind.Meal) "用餐记录" else "吃喝记录" } }
    val secondary = if (drink) details.drinkSubtitle(heading) else record.text.trim()
    return heading to secondary
}

