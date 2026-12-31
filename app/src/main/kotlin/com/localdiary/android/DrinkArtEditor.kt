package com.localdiary.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun DrinkArtLibrary(shops:List<DrinkShop>,close:()->Unit) {
    val drawings=shopDrawings()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val names=remember(drawings,shops){
        (drawings.values.map{it.name}.sorted()+shops.map{it.title}+TeaHouse.entries.map{it.title}).distinctBy(::artKey)
    }
    PanelPage("自定义店铺",close) {
        FeatureTip(Tip.DrinkArt)
        LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(vertical=12.dp)) {
            item {
                PanelCard {
                    PanelOption("画一家新店","",JournalIcons.Photo){editing=""}
                }
                PanelSection("店铺图案","已自定义 ${drawings.size} 家")
            }
            items(names,key=::artKey){name->
                val brand=TeaHouse.match(name)
                val custom=drawings[artKey(name)]
                Row(Modifier.fillMaxWidth().clip(personalCard).background(CardPaper)
                    .clickable {editing=name}.padding(horizontal=14.dp,vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    Image(custom.hostPainter(brand?.host?:R.drawable.drink_localtea),null,
                        Modifier.size(60.dp).background(brand?.paper?:Paper,personalCard).padding(3.dp))
                    Column(Modifier.weight(1f)){
                        Text(name,style=MaterialTheme.typography.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        QuietText(when {custom!=null->"我的画";brand!=null->"内置图案";else->"通用图案"})
                    }
                    Image(custom.sealPainter(brand?.mark?:R.drawable.drink_localtea_seal),null,Modifier.size(38.dp))
                    JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp).rotate(-90f),tint=SecondaryInk)
                }
            }
        }
    }
    editing?.let { name->
        key(name){DrinkArtEditor(name,drawings){editing=null}}
    }
}

@Composable private fun DrinkArtEditor(initial:String,drawings:Map<String,ShopDrawing>,close:()->Unit) {
    val app=LocalContext.current.applicationContext as DiaryApplication
    val old=drawings[artKey(initial)]
    var name by rememberSaveable {mutableStateOf(initial)}
    var host by remember { mutableStateOf(old?.host.orEmpty()) }
    var seal by remember { mutableStateOf(old?.seal.orEmpty()) }
    var forSeal by rememberSaveable {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    var warning by remember {mutableStateOf("")}
    var deleting by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri->
        if(uri!=null)scope.launch {
            busy=true
            warning=""
            try {
                val data=withContext(Dispatchers.IO){
                    val photo=requireNotNull(app.photos.decode(uri.toString(),ART_SIZE))
                    try {photo.stampData()} finally {photo.recycle()}
                }
                if(forSeal)seal=data else host=data
            }catch(e:Exception){
                if(e is kotlinx.coroutines.CancellationException)throw e
                warning="图片没能打开，换张 PNG 或 JPG 试试。"
            }finally {busy=false}
        }
    }
    val key=artKey(name)
    val brand=TeaHouse.match(name)
    val conflict=initial.isEmpty() && key in drawings
    val valid=name.isNotBlank() && !conflict && !busy && (host.isNotEmpty() || seal.isNotEmpty())
    fun save(remove:Boolean) {
        busy=true
        scope.launch {
            val value=ShopDrawing(brand?.title?:name.trim(),host,seal)
            val saved=withContext(Dispatchers.IO){
                val editor=app.drinkArtPrefs().edit()
                if(remove)editor.remove(key) else editor.putString(key,value.json())
                editor.commit()
            }
            busy=false
            if(saved)close() else warning="未能保存，请检查存储空间。"
        }
    }
    val art=ShopDrawing(name,host,seal)
    val mascot=art.hostPainter(brand?.host?:R.drawable.drink_localtea)
    val mark=art.sealPainter(brand?.mark?:R.drawable.drink_localtea_seal)
    PanelPage(if(initial.isBlank())"画一家新店" else "店铺图案",close,!busy,actions={
        ConfirmAction("保存店铺图案",valid){save(false)}
    }){
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(vertical=12.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            PanelCard {
                Row(Modifier.fillMaxWidth().background(brand?.paper?:Color(0xffeff3ef))
                    .padding(start=20.dp,end=14.dp,top=12.dp,bottom=12.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(name.ifBlank {"我的小店"},style=MaterialTheme.typography.titleLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                        QuietText("集章预览")
                    }
                    Image(mascot,null,Modifier.size(102.dp,88.dp))
                }
                Row(Modifier.fillMaxWidth().padding(vertical=14.dp,horizontal=12.dp),horizontalArrangement=Arrangement.SpaceEvenly){
                    repeat(5){i->Box(Modifier.size(42.dp).background(Paper,CircleShape),contentAlignment=Alignment.Center){
                        if(i<3)Image(mark,null,Modifier.size(38.dp)) else QuietText((i+1).toString())
                    }}
                }
            }
            if(initial.isBlank())PanelCard {
                PanelSection("店名")
                BasicTextField(name,{name=it.take(128)},Modifier.fillMaxWidth().padding(start=18.dp,end=18.dp,bottom=18.dp),
                    singleLine=true,enabled=!busy,textStyle=MaterialTheme.typography.bodyLarge.copy(color=Ink),
                    decorationBox={ field->Box {if(name.isEmpty())QuietText("和记饮品时的店名一致");field()} })
                if(conflict)Text("这家店已有自定义图案，请返回列表修改。",Modifier.padding(16.dp),color=MaterialTheme.colorScheme.error)
            }
            PanelCard {
                ArtRow("团子",host,mascot,!busy,{host=""}){forSeal=false;picker.launch(arrayOf("image/*"))}
                PanelRule()
                ArtRow("杯章",seal,mark,!busy,{seal=""}){forSeal=true;picker.launch(arrayOf("image/*"))}
            }
            Column(Modifier.padding(horizontal=10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                QuietText("只选一张时，两处共用。透明背景 PNG 效果最好。")
                QuietText("保存在本机，同一家店的新旧记录一起换图。")
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(warning.isNotBlank())Text(warning,color=MaterialTheme.colorScheme.error)
            }
            if(old!=null) {
                if(deleting)PanelCard {
                    PanelSection("移除自定义图案？")
                    Text("恢复默认图案，保留所有饮品记录。",Modifier.padding(horizontal=18.dp))
                    Row(Modifier.align(Alignment.End)){
                        TextButton({deleting=false}){Text("取消")}
                        TextButton({save(true)},enabled=!busy){Text("移除",color=MaterialTheme.colorScheme.error)}
                    }
                } else TextButton({deleting=true},enabled=!busy,modifier=Modifier.align(Alignment.CenterHorizontally)){Text("恢复默认图案")}
            }
        }
    }
}

@Composable private fun ArtRow(label:String,source:String,painter:Painter,enabled:Boolean,clear:()->Unit,pick:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=pick).padding(horizontal=16.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Image(painter,null,Modifier.size(50.dp).background(Paper,personalCard).padding(4.dp))
        Column(Modifier.weight(1f)){
            Text(label,style=MaterialTheme.typography.titleSmall)
            QuietText(if(source.isEmpty())"从相册选择" else "轻触更换")
        }
        if(source.isNotEmpty())TextButton(clear,enabled=enabled){Text("清除")}
        JournalIcon(JournalIcons.Photo,"选择"+label+"图片",Modifier.size(21.dp))
    }
}
