package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localdiary.android.data.*
import java.time.*
import kotlinx.coroutines.*

import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.*

internal enum class Fabric(val label:String,val pillow:Long,val phone:Long) {
    Fog("雾灰",0xff8c8c8c,0xff494949), Bay("海盐",0xff88a7be,0xff516e90),
    Moss("青苔",0xff91aa9e,0xff527569), Rose("豆沙",0xffc79c9b,0xffac676e),
    Taro("香芋",0xffa89cb8,0xff746888), Toast("烤栗",0xffc0a38a,0xff896850)
}
private val headwear=listOf(AvatarTrim.NONE,AvatarTrim.LEAF,AvatarTrim.FLOWER,AvatarTrim.BOW,AvatarTrim.CHERRIES,
    AvatarTrim.STAR,AvatarTrim.BERET,AvatarTrim.BOBBY_PIN,AvatarTrim.MOON,AvatarTrim.HEADPHONES)

internal data class Outfit(val cushion:Fabric=Fabric.Fog,val shell:Fabric=Fabric.Fog,
                           val accessory:AvatarTrim=AvatarTrim.NONE,val pet:AvatarTrim=AvatarTrim.NONE,
                           val fur:PetCoat=PetCoat.ORIGINAL) {
    fun encode()=listOf(cushion,shell,accessory,pet,fur).joinToString("/")
    companion object {
        fun parse(raw:String?):Outfit=runCatching {
            val a=raw.orEmpty().split("/")
            Outfit(Fabric.valueOf(a[0]),Fabric.valueOf(a[1]),AvatarTrim.valueOf(a[2]),AvatarTrim.valueOf(a[3]),PetCoat.valueOf(a[4]))
        }.getOrDefault(Outfit())
    }
}
internal fun android.content.Context.outfitPrefs()=getSharedPreferences("portrait",0)
internal fun android.content.Context.readOutfit()=Outfit.parse(outfitPrefs().getString("outfit",null))

internal class TrimPainter {
    private val painter=CanvasDrawScope()
    fun draw(c:android.graphics.Canvas,trim:AvatarTrim,coat:PetCoat=PetCoat.ORIGINAL) {
        val look=AvatarLook(trim=trim,petCoat=coat)
        painter.draw(Density(1f),LayoutDirection.Ltr,androidx.compose.ui.graphics.Canvas(c),Size(100f,100f)) {
            drawTrim(look)
        }
    }
}

@Composable internal fun Wardrobe(close:()->Unit) {
    val context=LocalContext.current
    var code by rememberSaveable { mutableStateOf(context.readOutfit().encode()) }
    val look=remember(code) { Outfit.parse(code) }
    val exit = editExit(code != remember { context.readOutfit().encode() },false,close)
    PanelPage("团子的衣柜",exit,actions={
        IconButton({code=Outfit().encode()}){JournalIcon(JournalIcons.Reset,"恢复原样")}
        ConfirmAction("保存装扮") {context.outfitPrefs().edit().putString("outfit",code).apply();close()}
    }) {
        FeatureTip(Tip.Wardrobe)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width=minOf(maxHeight*.32f,204.dp)
            Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
                MotionCanvas(Modifier.width(width)){c,w,h,_,s ->
                    outfit=look
                    paint(c,w,h,Pose.Typing,s)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom=20.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    PanelCard {
                        ClothRow("枕头",look.cushion,true){code=look.copy(cushion=it).encode()}
                        PanelRule()
                        ClothRow("手机壳",look.shell,false){code=look.copy(shell=it).encode()}
                    }
                    PanelCard {
                        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            Text("小配饰",style=MaterialTheme.typography.titleSmall)
                            CenteredOptions(headwear.size,5) { index ->
                                val item=headwear[index]
                                Column(Modifier.fillMaxWidth().clip(journalFieldShape)
                                    .background(if(item==look.accessory) QuietSurface else CardPaper)
                                    .clickable { code=look.copy(accessory=item).encode() }.padding(vertical=5.dp),
                                    horizontalAlignment=Alignment.CenterHorizontally) {
                                    MochiAvatar(AvatarLook(decorations=if(item==AvatarTrim.NONE) emptySet() else setOf(item)),Modifier.fillMaxWidth(.83f),false)
                                    Text(item.label,style=MaterialTheme.typography.labelSmall,maxLines=1)
                                }
                            }
                        }
                    }
                    PanelCard {
                        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text("陪我写日记",style=MaterialTheme.typography.titleSmall)
                            JournalSegments(listOf(AvatarTrim.NONE,AvatarTrim.CAT,AvatarTrim.DOG),look.pet,
                                {when(it){AvatarTrim.CAT->"小猫";AvatarTrim.DOG->"小狗";else->"自己写"}}){code=look.copy(pet=it).encode()}
                            if(look.pet!=AvatarTrim.NONE) Row {
                                PetCoat.entries.forEach { fur ->
                                    Swatch(fur.fur(look.pet==AvatarTrim.CAT),fur.label,look.fur==fur){code=look.copy(fur=fur).encode()}
                                }
                            }
                        }
                    }
                    QuietText("日常打字时穿上这套，节日和生日保留专属造型。")
                }
            }
        }
    }
}
@Composable private fun ClothRow(title:String,selected:Fabric,cushion:Boolean,set:(Fabric)->Unit) {
    Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=14.dp,bottom=6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            QuietText(selected.label)
        }
        Row { Fabric.entries.forEach { f ->
            Swatch(Color(if(cushion) f.pillow else f.phone),title+f.label,f==selected){set(f)}
        } }
    }
}
@Composable private fun RowScope.Swatch(color:Color,label:String,chosen:Boolean,set:()->Unit){
    Box(Modifier.weight(1f).height(46.dp).clip(CircleShape).clickable(onClick=set)
        .semantics{ contentDescription=label;selected=chosen },contentAlignment=Alignment.Center){
        Box(Modifier.size(35.dp).then(if(chosen) Modifier.border(1.6.dp,Ink,CircleShape) else Modifier)
            .padding(4.dp).background(color,CircleShape))
    }
}
