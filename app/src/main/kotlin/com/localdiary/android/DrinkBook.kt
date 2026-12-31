package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localdiary.android.data.Thought

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch

internal enum class TeaHouse(val title:String,val host:Int,val mark:Int,val paper:Color,vararg val names:String) {
    Hey("喜茶", R.drawable.drink_heytea,R.drawable.drink_heytea_seal,Color(0xfff3eff7),"heytea"),
    Yi("一点点",R.drawable.drink_yidiandian,R.drawable.drink_yidiandian_seal,Color(0xffeff5e9),"1点点","1點點","一點點"),
    Nai("奈雪",R.drawable.drink_nayuki,R.drawable.drink_nayuki_seal,Color(0xfffff0ee),"奈雪的茶","奈雪の茶","nayuki","naixue","naisnow"),
    Luck("瑞幸",R.drawable.drink_luckin,R.drawable.drink_luckin_seal,Color(0xffecf2fb),"瑞幸咖啡","luckin","luckincoffee"),
    Star("星巴克",R.drawable.drink_starbucks,R.drawable.drink_starbucks_seal,Color(0xffe9f3ef),"星巴克咖啡","starbucks","starbuckscoffee"),
    Jasmine("茉莉奶白",R.drawable.drink_molly,R.drawable.drink_molly_seal,Color(0xffeff3e9),"mollytea"),
    Chagee("霸王茶姬",R.drawable.drink_chagee,R.drawable.drink_chagee_seal,Color(0xfff9eeec),"chagee","霸王茶姬chagee"),
    Mixue("蜜雪冰城",R.drawable.drink_mixue,R.drawable.drink_mixue_seal,Color(0xfffff1ef),"蜜雪","mixue","mixueicecream&tea"),
    GoodMe("古茗",R.drawable.drink_goodme,R.drawable.drink_goodme_seal,Color(0xffeef4ec),"古民","goodme","古茗茶饮","guming"),
    Grandpa("爷爷不泡茶",R.drawable.drink_yeye,R.drawable.drink_yeye_seal,Color(0xfffff4e7),"wulongcha","爷爷不泡茶wulongcha"),
    Cotti("库迪咖啡",R.drawable.drink_cotti,R.drawable.drink_cotti_seal,Color(0xfffceeee),"库迪","cotti","cotticoffee"),
    Yogurt("茉酸奶",R.drawable.drink_moreyogurt,R.drawable.drink_moreyogurt_seal,Color(0xffedf5ef),"莫酸奶","moreyogurt"),
    Manner("Manner",R.drawable.drink_manner,R.drawable.drink_manner_seal,Color(0xffeef2f6),"mannercoffee","manner咖啡"),
    Kawangka("卡旺卡",R.drawable.drink_kawangka,R.drawable.drink_kawangka_seal,Color(0xfff8f2ea),"卡邦卡","kawangka","卡旺卡奶茶","comewonka","卡旺卡comewonka","comewonka卡旺卡"),
    Taibenniu("太犇牛",R.drawable.drink_taibenniu,R.drawable.drink_taibenniu_seal,Color(0xfffff1e4),"taibenniu","太犇牛手作奶茶","太犇牛奶茶","太犇牛手作茶铺"),
    Coco("CoCo都可",R.drawable.drink_coco,R.drawable.drink_coco_seal,Color(0xfffaefe0),"CoCo","都可","都可茶饮","coco鲜茶饮","CoCo都可茶饮"),
    ChaYan("茶颜悦色",R.drawable.drink_chayan,R.drawable.drink_chayan_seal,Color(0xfffaebed),"茶顏悅色","chayanyuese"),
    Ama("阿嬷手作",R.drawable.drink_ama,R.drawable.drink_ama_seal,Color(0xfff8f0e4),"阿嫲手作","阿嬤手作","阿妈手作","ahma","ahma手作","阿嬷手作ahma"),
    Chali("茶理宜世",R.drawable.drink_chali,R.drawable.drink_chali_seal,Color(0xffe7f3ed),"茶理宜世新中式鲜茶"),
    Huanong("茶话弄",R.drawable.drink_chahuanong,R.drawable.drink_chahuanong_seal,Color(0xfff5f0e5),"茶話弄","chahuanong"),
    Quchashan("去茶山",R.drawable.drink_quchashan,R.drawable.drink_quchashan_seal,Color(0xfff5eee3),"去茶山茶铺","quchashan","去茶山贵州茶饮"),
    Yueshan("茶月山",R.drawable.drink_chayueshan,R.drawable.drink_chayueshan_seal,Color(0xfff0f3e7),"COTX","COTX茶月山","茶月山COTX","茶月山潮汕茶店","茶月山潮汕工夫茶"),
    Shilon("郑世隆",R.drawable.drink_shilon,R.drawable.drink_shilon_seal,Color(0xfffbefe1),"郑世隆古法泰茶","鄭世隆","鄭世隆古法泰茶","shilon tea","郑世隆泰茶"),
    Koukou("蔻蔻椰",R.drawable.drink_koukou,R.drawable.drink_koukou_seal,Color(0xffeaf5f6),"蔻蔻椰鲜萃椰子水","蔻蔻椰椰子水","COCONUT WATER蔻蔻椰","寇寇椰"),
    Yee3("三号椰",R.drawable.drink_yee3,R.drawable.drink_yee3_seal,Color(0xfff1f5e9),"三號椰","Yee3","Yee3三号椰","Yee3丨三号椰","Yee3｜三号椰","三号椰Yee3","3号椰"),
    Tidoo("踢倒公园",R.drawable.drink_tidoo,R.drawable.drink_tidoo_seal,Color(0xffe9f4fb),"Tidoo Park","Tidoo Park踢倒公园","踢倒公园Tidoo Park","踢倒公園"),
    Yulian("裕莲茶楼",R.drawable.drink_yulian,R.drawable.drink_yulian_seal,Color(0xfffbefef),"裕蓮茶樓","cha of yulian","裕莲茶楼cha of yulian","裕莲"),
    Sanpingfang("三平方",R.drawable.drink_sanpingfang,R.drawable.drink_sanpingfang_seal,Color(0xfffff4da),
        "铜陵三平方","三平方奶茶","三平方奶茶店","三平方茶饮","三平方甜水铺","三平方园上","3平方","3㎡","3m²","3平方米","三平方茶","三平方的茶","three square","three square三平方");

    companion object {
        private val aliases = entries.flatMap { h -> (h.names.toList()+h.title).map { nameKey(it).replace(" ","") to h } }.toMap()
        fun exactAlias(compact:String) = aliases[compact]
        fun match(name:String):TeaHouse? {
            val normalized=nameKey(name)
            val main=normalized.substringBefore('(').substringBefore('·').replace(" ","")
            return aliases[main] ?: aliases.entries.firstOrNull { (alias,_) ->
                main.startsWith(alias) && main.endsWith("店") && main.length>alias.length+1
            }?.value
        }
    }
}

internal data class DrinkShop(val title:String,val brand:TeaHouse?,val orders:List<Thought>) {
    val pages get()=(orders.size+9)/10
    fun page(index:Int)=orders.subList(index*10,minOf(orders.size,index*10+10))
    val pageKey by lazy { versionOf(title) }
}
// Group known chains for the annual review only. Keep the original branch on each order.
// Keep old spellings together in historical counts even without a dedicated illustration.
private val formerShopNames = listOf(
    listOf("书亦烧仙草","书亦","书亦燒仙草","shuyi"),
    listOf("沪上阿姨","沪上阿姨鲜果茶","沪上阿姨鲜茶","aunteajenny"),
    listOf("益禾堂","yihetang"),
    listOf("甜啦啦","tianlala","甜啦啦鲜果茶"),
    listOf("7分甜","七分甜","7分甜杨枝甘露"),
    listOf("柠季","柠季手打柠檬茶","ningji","柠季柠檬茶"),
    listOf("LINLEE林里","LINLEE","林里","林里手打柠檬茶","LINLEE林里手打柠檬茶","林里柠檬茶","邻里柠檬茶"),
    listOf("挞柠","TANING","TANING挞柠","挞柠手打柠檬茶","挞柠果蔬茶","TANING挞柠果蔬茶"),
    listOf("柠檬向右","柠檬向右手打柠檬茶"),
    listOf("乐乐茶","LELECHA","LELECHA乐乐茶","乐乐茶LELECHA")
).flatMap { group -> group.map { nameKey(it).replace(" ","") to group.first() } }.toMap()

internal fun drinkShopKey(name:String):String {
    TeaHouse.match(name)?.let{return it.title}
    val base=nameKey(name).substringBefore('(').substringBefore('·').replace(" ","")
    return formerShopNames[base] ?: formerShopNames.entries.firstOrNull { (alias,_) ->
        base.startsWith(alias) && base.endsWith("店") && base.length>alias.length+1
    }?.value ?: nameKey(name)
}

// A stamp book combines a chain's branches. Repeating an order must keep
// branch names separate and use the spelling saved on the chosen record.
internal fun orderShopKey(name:String):String {
    val normalized = nameKey(name)
    val compact = normalized.replace(" ", "")
    val base = compact.substringBefore('(').substringBefore('·')
    val brand = TeaHouse.exactAlias(base)?.title ?: formerShopNames[base] ?: return normalized
    return brand + compact.drop(base.length)
}

internal data class UsualDrink(val latest:Thought, val count:Int)

internal fun DrinkShop.usualDrink():UsualDrink? {
    // Orders are chronological in a stamp book. Keep the first winner in a
    // tie, but use the most recent recipe for that drink, including its shop.
    val group = orders.filter { it.foodDetails.drinkName.isNotBlank() }
        .groupBy { nameKey(it.foodDetails.drinkName) }.values.maxByOrNull { it.size }
        ?.takeIf { it.size > 1 } ?: return null
    return UsualDrink(group.last(), group.size)
}

internal fun collectDrinkShops(drinks:List<Thought>)=drinks
    .filter { it.foodDetails.recordedKind==com.localdiary.android.data.FoodKind.Drink && it.foodDetails.shopName.isNotBlank() }
    .groupBy { drinkShopKey(it.foodDetails.shopName) }
    .map { (_,rows)->
        val brand=TeaHouse.match(rows.first().foodDetails.shopName)
        DrinkShop(brand?.title ?: rows.first().foodDetails.shopName.trim(),brand,rows.sortedWith(compareBy<Thought>{it.createdAt}.thenBy{it.id}))
    }.sortedWith(compareByDescending<DrinkShop>{it.orders.size}.thenByDescending{it.orders.last().createdAt})

internal data class CupArt(val host:Int,val seal:Int,val paper:Color)
private fun DrinkShop.art() = cupArt(brand, orders.last().foodDetails.typeOfDrink)
internal fun cupArt(brand:TeaHouse?,type:DrinkType):CupArt {
    brand?.let {return CupArt(it.host,it.mark,it.paper)}
    return when (type) {
        DrinkType.MilkTea -> CupArt(R.drawable.drink_localtea,R.drawable.drink_localtea_seal,Color(0xfffaf1e6))
        DrinkType.Coffee -> CupArt(R.drawable.drink_localcoffee,R.drawable.drink_localcoffee_seal,Color(0xfff4ede8))
        DrinkType.Other -> CupArt(R.drawable.drink_localjuice,R.drawable.drink_localjuice_seal,Color(0xfff9edec))
    }
}

@Composable internal fun DrinkBook(shops:List<DrinkShop>,visit:(Thought)->Unit) {
    var draw by rememberSaveable {mutableStateOf(false)}
    if(draw) DrinkDraw({draw=false},visit)
    @Composable fun drawButton() {
        TextButton({draw=true},contentPadding=PaddingValues(horizontal=9.dp)) {
            JournalIcon(JournalIcons.Cup,null,Modifier.size(17.dp),tint=DateAccent)
            Spacer(Modifier.width(4.dp))
            Text("抽一杯",color=DateAccent)
        }
    }
    var customizing by rememberSaveable {mutableStateOf(false)}
    if(customizing)DrinkArtLibrary(shops){customizing=false}
    if(shops.isEmpty()){
        PanelCard {
            PanelOption("饮品集章册","自定义店铺图案",JournalIcons.Cup){customizing=true}
            drawButton()
        }
        return
    }
    val pager=rememberPagerState {shops.size}
    var picker by rememberSaveable {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val currentShops by rememberUpdatedState(shops)
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("饮品集章册",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            drawButton()
        }
        FlowRow(Modifier.fillMaxWidth(),itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            TextButton({customizing=true},contentPadding=PaddingValues(horizontal=6.dp)){Text("自定义店铺")}
            TextButton({picker=true},contentPadding=PaddingValues(horizontal=6.dp)) {
                Text("全部店铺 · "+shops.size)
                JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp).rotate(-90f))
            }
        }
        HorizontalPager(pager,pageSpacing=12.dp,key={shops[it].pageKey}) { i->
            DrinkPage(shops[i],visit)
        }
    }
    if(picker) PanelPage("饮品集章册",{picker=false}) {
        ShopStamps(shops) { target ->
            picker=false
            scope.launch {
                val page = currentShops.indexOfFirst { it.title == target.title }
                if (page >= 0) pager.scrollToPage(page)
            }
        }
    }
}

internal fun DrinkShop.matchesShop(query:String):Boolean {
    val term = nameKey(query)
    return term.isEmpty() || nameKey(title).contains(term) || orders.any { it.foodDetails.matchesOrder(term) }
}

// On a small grid cell even a middle ellipsis can leave just “门店）”.
// Give an explicit branch its own space next to the cup count.
internal fun shopParts(title:String):Pair<String,String?> {
    val index = title.lastIndexOfAny(charArrayOf('（', '(', '·'))
    if (title.length <= 8 || index <= 0) return title to null
    val branch = title.substring(index+1).trim().trimEnd('）', ')').trimEnd()
    return if (branch.isBlank()) title to null else title.take(index).trimEnd() to branch
}

@Composable internal fun ShopStamps(shops:List<DrinkShop>,pick:(DrinkShop)->Unit) {
    val drawings=shopDrawings()
    val year=thoughtTime(shops.first().orders.first()).year
    var query by rememberLongText("drink/stamps/search")
    val canSearch = shops.size > 6
    if (canSearch) JournalSearch(query, { query=it }, "店名、饮品、口味", 0.dp, false)
    val term = if (canSearch) query.trim() else ""
    val matches = remember(shops,term) { shops.filter { it.matchesShop(term) } }
    val position = key(term) { rememberLazyGridState() }
    LazyVerticalGrid(GridCells.Adaptive(100.dp),state=position,horizontalArrangement=Arrangement.spacedBy(9.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=10.dp)) {
        item(span={GridItemSpan(maxLineSpan)}) {
            FlowRow(Modifier.fillMaxWidth().padding(start=6.dp,end=6.dp,bottom=6.dp),
                itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Text("${year} 年",style=MaterialTheme.typography.titleMedium)
                QuietText(if (term.isBlank()) "${shops.size} 家店  ·  ${shops.sumOf{it.orders.size}} 杯"
                    else if (matches.isEmpty()) "没有找到店铺" else "找到 ${matches.size} 家店")
            }
        }
        items(matches,key={it.pageKey}) { shop->
            val art=shop.art()
            val drawing=drawings[artKey(shop.title)]
            val stamp=drawing.sealPainter(art.seal)
            Column(Modifier.clip(personalCard).background(CardPaper).clickable {pick(shop)}.padding(bottom=11.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().background(art.paper).aspectRatio(1.1f),contentAlignment=Alignment.Center) {
                    Image(drawing.hostPainter(art.host),null,Modifier.fillMaxSize(.93f))
                    val pile=minOf(4,shop.orders.size/5)
                    if(pile>0) Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).width(24.dp).height(48.dp)){
                        repeat(pile) { n->
                            Image(stamp,null,Modifier.align(Alignment.BottomEnd)
                                .offset(y=(-8*n).dp).size(24.dp).rotate(if(n%2==0)6f else -6f))
                        }
                    }
                }
                val (name, branch) = shopParts(shop.title)
                Text(name,Modifier.padding(start=5.dp,end=5.dp,top=9.dp),style=MaterialTheme.typography.labelLarge,
                    maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                Row(Modifier.padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if (branch != null) Text(branch,Modifier.weight(1f,fill=false),style=MaterialTheme.typography.bodySmall,
                        color=SecondaryInk,maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                    Text("${shop.orders.size} 杯",style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                }
            }
        }
    }
}

@Composable internal fun DrinkPage(shop:DrinkShop,visit:(Thought)->Unit) {
    var previous by rememberSaveable(shop.pageKey,shop.pages){mutableIntStateOf(0)}
    val index=(shop.pages-1-previous).coerceIn(0,shop.pages-1)
    val orders=shop.page(index)
    val art=shop.art()
    val hue=art.paper
    val drawing=shopDrawings()[artKey(shop.title)]
    val host=drawing.hostPainter(art.host)
    val seal=drawing.sealPainter(art.seal)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(CardPaper)) {
        BoxWithConstraints(Modifier.fillMaxWidth().background(hue).padding(start=18.dp,end=12.dp,top=5.dp,bottom=4.dp)) {
            val style = MaterialTheme.typography.titleMedium
            val stack = shop.title.length > 8 && maxWidth < with(LocalDensity.current) { style.fontSize.toDp() * 10 + 96.dp }
            Column {
                if (stack) Text(shop.title, Modifier.fillMaxWidth().padding(top=7.dp),style=style,
                    maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        if (!stack) Text(shop.title,style=MaterialTheme.typography.titleLarge,
                            maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                        Text("共 ${shop.orders.size} 杯   ·   第 ${index+1} 张",style=MaterialTheme.typography.labelMedium,color=SecondaryInk)
                    }
                    if(orders.size==10) FullCardHug(host,seal,orders.last().id)
                    else Image(host,null,Modifier.size(if (stack) 62.dp else 82.dp))
                }
            }
        }
        Column(Modifier.padding(horizontal=10.dp,vertical=9.dp)){
            repeat(2){row->
                Row(Modifier.fillMaxWidth()) {
                    repeat(5){col->
                        val pos=row*5+col
                        val cup=orders.getOrNull(pos)
                        Box(Modifier.weight(1f).heightIn(min=48.dp).aspectRatio(1f).clip(CircleShape)
                            .then(if(cup==null)Modifier else Modifier.clickable(onClickLabel="查看这杯饮品"){visit(cup)}),
                            contentAlignment=Alignment.Center) {
                            if(cup==null)Box(Modifier.size(38.dp).background(Color(0xfff5f6f7),CircleShape),contentAlignment=Alignment.Center) {
                                Text((pos+1).toString(),style=MaterialTheme.typography.labelSmall,color=Color(0xff91969c))
                            } else {
                                val date=thoughtTime(cup)
                                Image(seal,
                                    "${date.monthValue}月${date.dayOfMonth}日 "+cup.foodDetails.drinkName,
                                    Modifier.size(49.dp).rotate((pos*7%15-7).toFloat()))
                            }
                        }
                    }
                }
            }
        }
        ReceiptFold()
        val first=shop.orders.first()
        val day=thoughtTime(first)
        val usual=remember(shop.orders) { shop.usualDrink() }
        if (usual != null) {
            val actions = LocalShortcuts.current
            val order = usual.latest.foodDetails
            Row(Modifier.fillMaxWidth().padding(end=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(onClickLabel="回看最近一次点单") { visit(usual.latest) }
                    .heightIn(min=48.dp).padding(start=18.dp,end=6.dp),
                    horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                    QuietText("常点")
                    Text(order.drinkName.trim(),Modifier.weight(1f,fill=false),style=MaterialTheme.typography.bodySmall,
                        maxLines=1,softWrap=false,overflow=TextOverflow.MiddleEllipsis)
                    QuietText("× ${usual.count}")
                }
                if (actions != null) IconButton({actions.start(RecordStart(RecordKind.Food,drink=order))}) {
                    JournalIcon(JournalIcons.Plus,"再喝一杯",Modifier.size(18.dp),tint=DateAccent)
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth().clickable {visit(first)}.padding(horizontal=18.dp,vertical=12.dp),
            horizontalArrangement=Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically) {
            if(orders.size==10) Text("集满十杯",style=MaterialTheme.typography.titleSmall) else Spacer(Modifier.width(1.dp))
            Row(verticalAlignment=Alignment.CenterVertically) {
                QuietText("回看第一杯 · "+day.monthValue+"月"+day.dayOfMonth+"日")
                JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp))
            }
        }
        if(shop.pages>1) {
            ReceiptFold()
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                IconButton({previous++},enabled=index>0){JournalIcon(JournalIcons.Back,"上一张")}
                QuietText("${index+1} / ${shop.pages}")
                IconButton({previous--},enabled=index<shop.pages-1){JournalIcon(JournalIcons.Forward,"下一张")}
            }
        }
    }
}
