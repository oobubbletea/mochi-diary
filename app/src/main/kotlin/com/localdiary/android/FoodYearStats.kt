package com.localdiary.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.Thought

private val mealTint = Color(0xFFA9BCB5)
private val drinkTint = Color(0xFF546E64)
private val otherTint = Color(0xFFC5C6C9)

private data class FoodMonth(val meals: Int, val drinks: Int, val other: Int) {
    val total get() = meals + drinks + other
}

// A legacy drink can have a name but no explicit kind. Conversely, a meal
// without a drink name is not an "other" beverage.
private fun FoodDetails.matchesDrink(type: DrinkType) =
    recordedKind == FoodKind.Drink && typeOfDrink == type

internal fun foodMonthRecords(records: List<Thought>, year: Int, month: Int, filter: DrinkType?) =
    records.filter { record ->
        val date = thoughtTime(record)
        date.year == year && date.monthValue == month &&
            (filter == null || record.foodDetails.matchesDrink(filter))
    }

@Composable
internal fun FoodYearStatsContent(records: List<Thought>, visit:(Thought)->Unit={}, browse:((String,String,DrinkType?)->Unit)?=null) {
    val byKind = remember(records) { records.groupBy { it.foodDetails.recordedKind } }
    val drinks = byKind[FoodKind.Drink].orEmpty()
    val meals = byKind[FoodKind.Meal].orEmpty()
    val other = byKind[null].orEmpty()
    var selection by rememberSaveable { mutableStateOf<DrinkType?>(null) }
    // The last drink may be removed or changed to a meal while viewing the month.
    val filter = selection.takeIf { drinks.isNotEmpty() }
    val subset = remember(drinks, filter) {
        if (filter == null) drinks else drinks.filter { it.foodDetails.matchesDrink(filter) }
    }
    val drinksByName = remember(subset) { counts(subset.map { it.foodDetails.drinkName }) }
    if (records.isEmpty()) {
        Text("这一年还没有吃喝记录", style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
        DrinkBook(emptyList(),visit)
        return
    }
    if (drinks.isNotEmpty()) {
        JournalSegments(listOf(null)+DrinkType.entries,filter,{it?.label?:"全部"}) {selection=it}
    }
    val shops = remember(subset) { collectDrinkShops(subset) }
    val shopRanking = remember(shops) {
        shops.map { NameCount(it.title, it.orders.size) }
            .sortedWith(compareByDescending<NameCount> { it.count }.thenBy { it.name }).take(5)
    }
    if (filter != null && subset.isEmpty()) {
        JournalEmptyState("这一类还没有记录","",JournalIcons.Cup)
        DrinkBook(emptyList(),visit)
        return
    }
    if (filter != null) RecordCounts(listOf(
        (if (filter==DrinkType.Other) "杯其他饮品" else "杯${filter.label}") to subset.size,
        "款饮品" to drinksByName.size,
        "家饮品店" to shops.size
    )) else RecordCounts(buildList {
        add("次用餐" to meals.size)
        add("杯饮品" to drinks.size)
        add("家饮品店" to shops.size)
        if (other.isNotEmpty()) add("条未分类" to other.size)
    })
    val monthly = remember(records,filter) {
        val mealCounts = (if(filter==null) meals else emptyList()).groupingBy { thoughtTime(it).monthValue }.eachCount()
        val drinkCounts = subset.groupingBy { thoughtTime(it).monthValue }.eachCount()
        val otherCounts = (if(filter==null) other else emptyList()).groupingBy { thoughtTime(it).monthValue }.eachCount()
        (1..12).map { FoodMonth(mealCounts[it] ?: 0, drinkCounts[it] ?: 0, otherCounts[it] ?: 0) }
    }
    FoodMonthChart(monthly,filter,browse?.let { open -> { month -> open("foodMonth",month.toString(),filter) } })
    key(filter) { DrinkBook(shops,visit) }
    if (subset.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardPaper)) {
            Box(Modifier.fillMaxWidth().background(Color(0xFFF7FAF8))) {
                DrinkRanking("常喝的店", "次", shopRanking,
                    if (filter==null) "合计  ${subset.size} 杯" else null, browse?.let { f -> { value -> f("shop",value,filter) } })
            }
            ReceiptFold()
            DrinkRanking("常点的饮品", "杯", drinksByName.take(10),browse=browse?.let { f -> { value -> f("drink",value,filter) } })
        }
    }
}

@Composable
private fun FoodMonthChart(monthly: List<FoodMonth>, filter: DrinkType?, open: ((Int) -> Unit)?) {
    val tint=when(filter) {
        DrinkType.Coffee -> Color(0xFF946E55)
        DrinkType.MilkTea -> Color(0xFFB47E60)
        else -> drinkTint
    }
    val maximum = monthly.maxOf { it.total }.coerceAtLeast(1)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        // At small widths a 48 dp touch target could reach the centre of
        // an adjacent empty month. Keep a shared vertical scale across both rows.
        val across = if (maxWidth < maxOf(312.dp, 264.dp * scale)) 6 else 12
        val stackLegend = maxWidth < 235.dp * scale && monthly.any { it.other > 0 }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val legend: @Composable () -> Unit = {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if (monthly.any { it.meals > 0 }) ChartLegend(mealTint,"用餐")
                    if (monthly.any { it.drinks > 0 }) ChartLegend(tint,filter?.label ?: "饮品")
                    if (monthly.any { it.other > 0 }) ChartLegend(otherTint,"未分类")
                }
            }
            if (stackLegend) {
                Text("每月记录", style = MaterialTheme.typography.titleMedium)
                legend()
            } else Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                Text("每月记录", Modifier.weight(1f), style=MaterialTheme.typography.titleMedium)
                legend()
            }
            for (start in monthly.indices step across) Row(Modifier.fillMaxWidth()) {
                for (index in start until minOf(start + across, monthly.size)) {
                    FoodMonthColumn(index + 1, monthly[index], maximum, filter, tint, open)
                }
            }
        }
    }
}

@Composable
private fun RowScope.FoodMonthColumn(month: Int, data: FoodMonth, maximum: Int, filter: DrinkType?,
    tint: Color, open: ((Int) -> Unit)?) {
    val scale = LocalDensity.current.fontScale
    val style = MaterialTheme.typography.labelSmall
    val sizing = TextAutoSize.StepBased(8.sp,style.fontSize,.5.sp)
    val (meal, drink, other) = data
    val total = data.total
    val action = if (total > 0 && open != null) Modifier.clip(RoundedCornerShape(10.dp))
        .clickable(onClickLabel="查看${month}月记录", role=androidx.compose.ui.semantics.Role.Button) { open(month) }
        else Modifier
    Column(Modifier.weight(1f).then(action).clearAndSetSemantics {
        contentDescription = if (filter == null) "${month}月，用餐${meal}次，饮品${drink}杯" +
            if (other > 0) "，未分类${other}条" else ""
        else "${month}月，${if(filter == DrinkType.Other) "其他饮品" else filter.label}${drink}杯"
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(maxOf(80.dp, 52.dp + 18.dp * scale)), contentAlignment = Alignment.BottomCenter) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (total > 0) Text(total.toString(), style=style, color=SecondaryInk, maxLines=1, autoSize=sizing)
                Column(Modifier.width(10.dp).clip(CircleShape)) {
                    if (drink > 0) Spacer(Modifier.fillMaxWidth().height((50f * drink / maximum).dp).background(tint))
                    if (meal > 0) Spacer(Modifier.fillMaxWidth().height((50f * meal / maximum).dp).background(mealTint))
                    if (other > 0) Spacer(Modifier.fillMaxWidth().height((50f * other / maximum).dp).background(otherTint))
                    if (total == 0) Spacer(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                }
            }
        }
        Text(month.toString(), Modifier.padding(top = 4.dp), style=style, maxLines=1, autoSize=sizing,
            color = if (total > 0 && open != null) DateAccent else SecondaryInk)
    }
}

@Composable
private fun ChartLegend(color: Color, name: String) {
    Spacer(Modifier.size(7.dp).background(color, CircleShape))
    Text(name, style = MaterialTheme.typography.labelSmall, color = SecondaryInk)
}

@Composable
internal fun ReceiptFold() {
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val middle = size.height / 2
        val inset = 16.dp.toPx()
        drawLine(Hairline, Offset(inset, middle), Offset(size.width - inset, middle),
            strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        drawCircle(Paper, middle, Offset(0f, middle))
        drawCircle(Paper, middle, Offset(size.width, middle))
    }
}

@Composable
private fun DrinkRanking(label: String, countUnit: String, ranking: List<NameCount>, total:String? = null,browse:((String)->Unit)?=null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Column(Modifier.fillMaxWidth().clickable(enabled=browse!=null && ranking.isNotEmpty()){ ranking.firstOrNull()?.let{browse?.invoke(it.name)} },verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = SecondaryInk)
                if(total!=null) Text(total,style=MaterialTheme.typography.labelLarge,color=drinkTint)
            }
            val first = ranking.firstOrNull()
            if (first != null) {
                Text(first.name, style = MaterialTheme.typography.titleLarge, color = Ink)
                Text("${first.count} $countUnit", style = MaterialTheme.typography.labelMedium, color = drinkTint)
            } else {
                Text("尚未填写", style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
            }
        }
        if (ranking.size > 1) Spacer(Modifier.height(8.dp))
        ranking.drop(1).forEach { item ->
            Row(Modifier.fillMaxWidth().clickable(enabled=browse!=null){browse?.invoke(item.name)}.heightIn(min=40.dp).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, Modifier.weight(1f), style = if (item.count == ranking.first().count)
                    MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, color = Ink)
                Text("${item.count} $countUnit", style = MaterialTheme.typography.labelMedium, color = SecondaryInk)
            }
        }
    }
}
