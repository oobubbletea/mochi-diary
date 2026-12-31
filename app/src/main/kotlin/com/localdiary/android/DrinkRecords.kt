package com.localdiary.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.DrinkTemperature
import com.localdiary.android.data.DrinkSugar
import com.localdiary.android.data.FoodDetails
import com.localdiary.android.data.FoodKind
import com.localdiary.android.data.Thought
import java.text.Normalizer
import java.util.Locale

internal enum class DrinkType(val label:String) { Coffee("咖啡"),MilkTea("奶茶"),Other("其他") }
private val milkTeas=Regex("奶茶|鲜奶茶|珍奶|奶绿|奶青|奶乌|奶盖茶|波霸奶|红茶拿铁|乌龙茶拿铁|茉莉茶拿铁|伯牙绝弦|幽兰拿铁|milk[ -]?tea|bubble tea|boba")
private val coffees=Regex("咖啡|美式|拿铁|卡布|摩卡|澳白|浓缩|冷萃|馥芮白|玛奇朵|冰滴|dirty|coffee|latte|espresso|americano|cappuccino|mocha|flat white|cold brew")
internal fun drinkType(name:String,override:String?=null):DrinkType {
    DrinkType.entries.find{it.name==override}?.let{return it}
    val normalized=nameKey(name)
    return when {
        milkTeas.containsMatchIn(normalized)->DrinkType.MilkTea
        listOf("抹茶拿铁","matcha latte","可可牛奶","柠檬茶").any(normalized::contains)->DrinkType.Other
        coffees.containsMatchIn(normalized)->DrinkType.Coffee
        else->DrinkType.Other
    }
}
internal val FoodDetails.typeOfDrink get()=drinkType(drinkName,drinkCategory)

internal fun rankedDrinkOrders(
    food: List<Thought>, year: Int, category: DrinkType?, byShop: Boolean, target: String
): List<Thought> {
    val key = if (byShop) drinkShopKey(target) else nameKey(target)
    return food.filter {
        val d = it.foodDetails
        d.recordedKind == FoodKind.Drink && thoughtTime(it).year == year &&
            (category == null || category == d.typeOfDrink) &&
            (if (byShop) drinkShopKey(d.shopName) else nameKey(d.drinkName)) == key
    }
}

internal fun FoodDetails.drinkSubtitle(title: String) =
    listOfNotNull(shopName.trim().takeIf { it.isNotBlank() && it != title }, drinkTemperature?.label, drinkSugar?.label)
        .joinToString(" · ")

@Composable
internal fun TemperatureOptions(current: DrinkTemperature?, enabled: Boolean, choose: (DrinkTemperature?) -> Unit) {
    OrderOptions(DrinkTemperature.entries,current,enabled,{it.label},choose)
}

@Composable
internal fun SugarOptions(current: DrinkSugar?,enabled:Boolean,choose:(DrinkSugar?)->Unit) {
    OrderOptions(DrinkSugar.entries,current,enabled,{it.label},choose)
}

@Composable
private fun <T> OrderOptions(options:List<T>,current:T?,enabled:Boolean,label:(T)->String,choose:(T?)->Unit){
    val style = if (options.size > 5) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val labels = options.map(label)
    val density = LocalDensity.current
    val widths = remember(labels, style, measurer, density) {
        labels.map { with(density) {
            maxOf(34.dp.roundToPx(), measurer.measure(it, style=style, maxLines=1).size.width + 6.dp.roundToPx())
        } }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
        // Keep an even row where possible, lending extra space to 正常冰
        // before splitting long labels into a second row at large font sizes.
        val available = constraints.maxWidth - with(density) { 6.dp.roundToPx() }
        val widest = widths.max()
        val proportional = widest * options.size > available && widths.sum() <= available
        val columns = if (widths.sum() <= available) options.size
            else (available / widest).coerceIn(1, (options.size + 1) / 2)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(androidx.compose.ui.graphics.Color(0xFFF4F5F6)).padding(3.dp).selectableGroup()) {
            for (group in options.indices.chunked(columns)) Row(Modifier.fillMaxWidth()) {
                for (index in group) {
                    val option = options[index]
                    val selected = option == current
                    Box(Modifier.weight(if (proportional) widths[index].toFloat() else 1f).clip(CircleShape)
                        .background(if (selected) DateWash else androidx.compose.ui.graphics.Color.Transparent)
                        .selectable(selected, enabled, role = Role.RadioButton) { choose(if (selected) null else option) }
                        .heightIn(min = 34.dp).padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
                        Text(labels[index], style=style, color=if (selected) DateAccent else SecondaryInk)
                    }
                }
            }
        }
    }
}

internal enum class FoodField(val label: String) { Shop("店名"), Drink("饮品名") }

internal val FoodDetails.recordedKind: FoodKind?
    get() = foodKind ?: FoodKind.Drink.takeIf { drinkName.isNotBlank() }

internal fun nameKey(name: String) = Normalizer.normalize(name.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)

internal data class NameCount(val name: String, val count: Int)
internal fun counts(names: List<String>): List<NameCount> =
    names.filter(String::isNotBlank).groupBy(::nameKey).values
        .map { NameCount(it.first().trim(), it.size) }
        .sortedWith(compareByDescending<NameCount> { it.count }.thenBy { it.name })

@Composable
internal fun FoodKindSwitch(current: FoodKind?, enabled: Boolean, onSelect: (FoodKind) -> Unit) {
    Row(Modifier.widthIn(max=156.dp).fillMaxWidth().clip(CircleShape).background(ClayWash)
        .padding(3.dp).selectableGroup()) {
        for (option in listOf(FoodKind.Meal, FoodKind.Drink)) {
            val selected = current == option
            Row(Modifier.weight(1f).heightIn(min=36.dp).clip(CircleShape)
                .background(if(selected) CardPaper else ClayWash)
                .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(option) }),
                horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                JournalIcon(if (option == FoodKind.Meal) JournalIcons.Meal else JournalIcons.Cup,
                    null,Modifier.size(18.dp),tint=if(selected) Ink else SecondaryInk)
                Spacer(Modifier.width(6.dp))
                Text(if (option == FoodKind.Meal) "吃" else "喝", style = MaterialTheme.typography.titleSmall,
                    color = if (selected) Ink else SecondaryInk)
            }
        }
    }
}

@Composable
internal fun FoodNameField(field: FoodField, value: String, change: (String) -> Unit, enabled: Boolean, primary: Boolean,
    onFocus: (Boolean) -> Unit) {
    OrderField(if(field==FoodField.Shop) JournalIcons.Store else JournalIcons.Cup,primary) {
        RecordInput(value, change, if (field == FoodField.Shop) "店名（选填）" else "饮品名",
            Modifier.fillMaxWidth().onFocusChanged { onFocus(it.hasFocus) }.padding(vertical = if(primary)12.dp else 10.dp),
            style = if (primary) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
            enabled = enabled, maxLines = 1)
    }
}

internal fun previousOrder(records: List<Thought>, shop: String, drink: String, editingId: String?, atTime: Long): String? {
    if (shop.isBlank() || drink.isBlank()) return null
    val shopKey = orderShopKey(shop)
    val drinkKey = nameKey(drink)
    return records.asSequence().filter { r ->
        val details = r.foodDetails
        r.id != editingId && r.createdAt <= atTime && r.deletedAt == null && details.recordedKind == FoodKind.Drink &&
            details.nextOrder.isNotBlank() && nameKey(details.drinkName)==drinkKey && orderShopKey(details.shopName)==shopKey
    }.maxWithOrNull(compareBy<Thought> { it.createdAt }.thenBy { it.id })?.foodDetails?.nextOrder
}

internal fun previousDrinkNotes(records: List<Thought>, shop: String, editingId: String?, atTime: Long): Map<String, String> {
    if (shop.isBlank()) return emptyMap()
    val shopKey = orderShopKey(shop)
    return records.asSequence().filter { it.id != editingId && it.createdAt <= atTime && it.deletedAt==null && it.text.isNotBlank() &&
                it.foodDetails.recordedKind == FoodKind.Drink && orderShopKey(it.foodDetails.shopName) == shopKey }
            .sortedWith(latestOrderFirst).distinctBy { nameKey(it.foodDetails.drinkName) }
            .associate { nameKey(it.foodDetails.drinkName) to it.text.trim() }
}

internal fun FoodDetails.cupKey() = drinkShopKey(shopName) to nameKey(drinkName)
internal fun FoodDetails.branchCupKey() = orderShopKey(shopName) to nameKey(drinkName)

internal fun orderHistory(history:List<Thought>,editingId:String?,atTime:Long) =
    history.filter { it.deletedAt==null && it.id!=editingId && it.createdAt<=atTime }

private val latestOrderFirst = compareByDescending<Thought> { it.createdAt }.thenByDescending { it.id }

internal fun repeatOrders(history:List<Thought>,category:String?,byBranch:Boolean=true):List<Thought> =
    history.asSequence().filter {
        val cup=it.foodDetails
        it.deletedAt==null && cup.recordedKind==FoodKind.Drink &&
            cup.drinkName.isNotBlank() && (category==null || cup.typeOfDrink.name==category)
    }.sortedWith(latestOrderFirst).distinctBy {
        if (byBranch) it.foodDetails.branchCupKey()
        else it.foodDetails.cupKey()
    }.toList()

internal fun FoodDetails.matchesOrder(query:String):Boolean {
    if (query.isBlank()) return true
    val shop = nameKey(shopName)
    val drink = nameKey(drinkName)
    val term = nameKey(query)
    if ((shop + drink).contains(term)) return true
    val canonical = nameKey(orderShopKey(shopName))
    val recipe = drinkTemperature?.label.orEmpty() + drinkSugar?.label.orEmpty()
    // All words must describe this order. Do not borrow a flavour or
    // temperature from another visit to the same chain.
    return term.split(' ').all { shop.contains(it) || drink.contains(it) || canonical.contains(it) || recipe.contains(it) }
}

// Names often differ only at the end. Keep the two names and the actual
// temperature/sugar choices on separate lines in a narrow receipt.
@Composable internal fun DrinkOrderInfo(order:FoodDetails, modifier:Modifier=Modifier, large:Boolean=false) {
    val shop = order.shopName.trim()
    val options = order.drinkSubtitle(shop)
    Column(modifier, verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(order.drinkName, style=if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            maxLines=1, softWrap=false, overflow=TextOverflow.MiddleEllipsis)
        if (shop.isNotEmpty() && shop != order.drinkName) {
            val style = MaterialTheme.typography.bodySmall
            val (brand, branch) = shopParts(shop)
            // At large type sizes a middle ellipsis may leave only “门店）”,
            // hiding the very character that distinguishes two branches.
            if (branch != null && LocalDensity.current.fontScale >= 1.7f) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(brand, Modifier.weight(1f, fill = false), color = SecondaryInk,
                        style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    Text(branch, Modifier.widthIn(max = 112.dp), color = SecondaryInk,
                        style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.MiddleEllipsis)
                }
            } else Text(shop, color = SecondaryInk, style = style, maxLines = 1,
                softWrap = false, overflow = TextOverflow.MiddleEllipsis)
        }
        if (options.isNotEmpty()) Text(options, style=MaterialTheme.typography.bodySmall, color=SecondaryInk)
    }
}

@Composable internal fun RepeatDrinkList(orders:List<Thought>, pick:(FoodDetails)->Unit) {
    var query by rememberLongText("drink/repeat/search")
    val canSearch = orders.size > 5
    if (canSearch) JournalSearch(query, {query=it}, "店名、饮品、口味", 0.dp, false)
    val drawings = shopDrawings()
    val term = if (canSearch) query.trim() else ""
    val matches = remember(orders,term) { orders.filter { it.foodDetails.matchesOrder(term) } }
    val position = key(term) { rememberLazyListState() }
    LazyColumn(state=position,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if (matches.isEmpty()) item { QuietText("没有找到这杯饮品") }
        items(matches, key={it.id}) { row ->
            Surface(onClick={pick(row.foodDetails)}, shape=personalCard, color=QuietSurface.copy(alpha=.65f)) {
                Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(34.dp).background(CardPaper,CircleShape), contentAlignment=Alignment.Center) {
                        val order = row.foodDetails
                        val (shopKey, seal) = remember(order.shopName,order.drinkName,order.drinkCategory) {
                            val brand = TeaHouse.match(order.shopName)
                            artKey(order.shopName) to cupArt(brand,order.typeOfDrink).seal
                        }
                        Image(drawings[shopKey].sealPainter(seal),null,Modifier.size(27.dp))
                    }
                    DrinkOrderInfo(row.foodDetails, Modifier.weight(1f))
                    JournalIcon(JournalIcons.Forward,null,Modifier.size(16.dp),tint=SecondaryInk)
                }
            }
        }
    }
}

// Draw without replacement. At the boundary, keep the last cup out of the first slot.
internal fun drinkRound(size:Int,last:Int?=null,random:kotlin.random.Random=kotlin.random.Random.Default):List<Int> {
    val order=MutableList(size){it}
    order.shuffle(random)
    if(size>1 && order.first()==last)java.util.Collections.swap(order,0,random.nextInt(1,size))
    return order
}

@Composable
internal fun FoodHistoryBar(records: List<Thought>, field: FoodField, query: String, shop: String,
                           notes: Map<String, String>, onPick: (String) -> Unit) {
    val history = remember(records, field, shop) {
        if (field == FoodField.Shop) counts(records.map { it.foodDetails.shopName }).map { it.name }
        else {
            val drinks = records.map { it.foodDetails }.filter { it.recordedKind == FoodKind.Drink }
            val key = orderShopKey(shop)
            val local = if (shop.isBlank()) emptyList() else drinks.filter { orderShopKey(it.shopName)==key }
            (counts(local.map { it.drinkName }) + counts(drinks.map { it.drinkName }))
                .distinctBy { nameKey(it.name) }.map { it.name }
        }
    }
    val matches = remember(history, query) {
        val term = nameKey(query)
        history.filter { nameKey(it).contains(term) }.sortedBy { !nameKey(it).startsWith(term) }
    }
    if (matches.isEmpty()) return
    val rowState = key(field, query) { rememberLazyListState() }
    LazyRow(Modifier.fillMaxWidth().background(CardPaper), state = rowState, contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        item { Text("历史" + field.label, color = SecondaryInk, style = MaterialTheme.typography.labelMedium) }
        items(matches, key = { it }) { name ->
            val note = if (field == FoodField.Drink) notes[nameKey(name)] else null
            val shape = if (note == null) CircleShape else RoundedCornerShape(16.dp)
            TextButton(onClick = { onPick(name) }, shape = shape, modifier = Modifier.padding(vertical = 4.dp)
                .background(QuietSurface, shape)) {
                Column(Modifier.widthIn(max = 188.dp)) {
                    // Branch names and flavour variants often differ only at the end.
                    Text(name, maxLines = 1, softWrap = false, overflow = TextOverflow.MiddleEllipsis)
                    if (note != null) {
                        Text("上次：$note", style = MaterialTheme.typography.bodySmall, color = SecondaryInk,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
