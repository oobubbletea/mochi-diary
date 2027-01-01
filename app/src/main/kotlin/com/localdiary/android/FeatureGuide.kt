package com.localdiary.android

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val TIP_SWITCH = "featureTips"

internal enum class TipGroup(val label: String) {
    WRITE("写记录"), PHOTO("照片"), MEMORY("回看与收藏"), MAP("地图"), PROFILE("我的")
}

// Used by both the first-visit hint and the browsable guide. Keep enum names stable on upgrade.
internal enum class Tip(val group: TipGroup, val title: String, val text: String, val pose: Pose) {
    Diary(TipGroup.WRITE,"写日记","点日期可以补记。选中文字后点 Aa 调整格式，照片和对话会插在光标处。",Pose.Typing),
    Thought(TipGroup.WRITE,"碎碎念","点对话气泡，手动记下聊天或识别截图。点唱片记书影音。",Pose.Daydream),
    Meal(TipGroup.WRITE,"吃喝","选「喝」可以记冰量和甜度。填上店名，下次还能翻到上回的点法。",Pose.Pearls),
    Weather(TipGroup.WRITE,"天气与体感","天气和体感可以各选一个。再点一次就能取消。",Pose.Water),
    Chat(TipGroup.WRITE,"对话","点顶部人像选一位或多位朋友。写每句话前选发言人，点气泡也能改。",Pose.Thinking),
    Place(TipGroup.WRITE,"选择地点","点「使用当前位置」后，地点名称还可以自己改。",Pose.Lookup),
    Album(TipGroup.PHOTO,"选照片","点放大镜，左右滑着看，勾选右上角。也可以在相册里长按滑动连选。",Pose.Album),
    Tray(TipGroup.PHOTO,"照片托盘","点正文选位置，再点照片或视频。长按可放大、左右翻看或移出托盘。全部插入会跳过已插入的内容。",Pose.HugPhoto),
    CalendarPhoto(TipGroup.PHOTO,"照片日历","选中有照片的那一天，点「挑选当天封面」就能换日历上的小照片。",Pose.Album),
    DayPhotos(TipGroup.PHOTO,"照片回顾","点时间或日期回到原记录。切到「按月看」，可以把照片做成拍贴。",Pose.OldPhoto),
    Gallery(TipGroup.PHOTO,"记录照片","在「全部记录」点照片图标，按月份翻照片，还可以选两张做今昔对比。",Pose.OldPhoto),
    Compare(TipGroup.PHOTO,"今昔对比","选好两张照片后，左右拖动分界线，也可以交换左右。",Pose.Flip),
    Booth(TipGroup.PHOTO,"拍贴机","点下方的小照片就能单独换一格。点相纸可以放大预览。",Pose.HugPhoto),
    Colors(TipGroup.PHOTO,"本月拾色","点右上角播放，滑动就停下。点照片看原图。",Pose.Album),
    Reader(TipGroup.MEMORY,"读日记","轻点正文收起工具栏，长按摘一句。点 Aa 调整阅读样式。",Pose.Read),
    History(TipGroup.MEMORY,"全部记录","按日记、碎碎念或吃喝分开翻。点右上角的照片图标看相册。",Pose.Books),
    Search(TipGroup.MEMORY,"搜索","不输关键词也能搜。点搜索框旁的筛选图标，按日期或心情找记录。",Pose.Seek),
    Summary(TipGroup.MEMORY,"年度总结","点年份切换到往年。点吃喝柱图或碎碎念热力图，翻看当月记录。",Pose.Flip),
    Favorite(TipGroup.MEMORY,"收藏与专题","单条收藏留下一段话或一张照片。想把几条记录串起来，就选「专题收藏」。",Pose.Archive),
    Topic(TipGroup.MEMORY,"新建专题","点团子换个封面，再从下方挑记录。把记录移出专题，原文还会留在日历里。",Pose.Books),
    Wish(TipGroup.MEMORY,"想做的小事","做完一件小事，可以把当天的记录和它连起来。",Pose.Check),
    Shuffle(TipGroup.MEMORY,"随便翻翻","可以只翻和某个人有关的记录，也可以再选「有照片」。",Pose.OldPhoto),
    Map(TipGroup.MAP,"地图","点定位按钮找自己，点图钉回看记录。缩小时，附近的图钉会合成一个数字。",Pose.Lookup),
    Travel(TipGroup.MAP,"地图时光机","点播放按日期回看足迹，暂停后可以慢慢看。",Pose.Flip),
    City(TipGroup.MAP,"城市邮戳","打开一座城市，点邮戳就能换成自己画的图案。",Pose.Seal),
    Profile(TipGroup.PROFILE,"我的","点右上角的设置，随时可以重看使用指引，或关闭这些提示。",Pose.Open),
    Person(TipGroup.PROFILE,"人物","给朋友加上昵称或别名，写记录时提到这些称呼也能归到同一个人。",Pose.Books),
    Avatar(TipGroup.PROFILE,"捏团子头像","表情和脑袋里的想法可以分开选。试试让困困的团子梦到面包。",Pose.Daydream),
    Wardrobe(TipGroup.PROFILE,"团子的衣柜","枕头、手机壳和配饰都能换。点右上角的回转箭头可以恢复原样。",Pose.Typing),
    Medals(TipGroup.PROFILE,"小成就","点还没拆开的信封，能偷看一条解锁线索。",Pose.SealBox),
    DrinkArt(TipGroup.MEMORY,"自定义店铺","点「画一家新店」添加自己的图案。选已有店铺，也能换掉默认图案。",Pose.Pearls),
    Dates(TipGroup.PROFILE,"生日与纪念日","生日和纪念日都能选公历或农历。朋友的生日填在「人物」里，日历上会有小帽子。",Pose.Seal),
    Health(TipGroup.PROFILE,"健康记录","在家可以记身体情况和体温。去医院时，可以把报告附在就医记录里。",Pose.Read),
    Letter(TipGroup.PROFILE,"给未来的信","选好收信的日子，到那天就能在日历里拆信。",Pose.SealBox),
    Drafts(TipGroup.PROFILE,"草稿箱","点草稿接着写。不想留的那份，点旁边的垃圾桶。",Pose.Typing),
    Backup(TipGroup.PROFILE,"备份与恢复","换手机前先导出备份，把文件传到新手机，再到这里恢复。",Pose.Archive)
}

private class TipHost(val prefs: SharedPreferences) {
    var visible by mutableStateOf<Tip?>(null)
}
private val LocalTipHost = staticCompositionLocalOf<TipHost?> { null }

// A dialog has its own window. Attach a host inside it so tips never steal input focus.
@Composable
internal fun FeatureGuideHost(
    preferences: SharedPreferences? = null,
    content: @Composable () -> Unit
) {
    val prefs = preferences ?: LocalTipHost.current?.prefs
    if (prefs == null) { content(); return }
    val host = remember(prefs) { TipHost(prefs) }
    CompositionLocalProvider(LocalTipHost provides host) {
        Box(Modifier.fillMaxSize().pointerInput(host) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed=false)
                host.visible = null
            }
        }) {
            content()
            val tip = host.visible
            if (tip != null) {
                Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().imePadding()
                    .padding(horizontal=16.dp).padding(bottom=84.dp)) {
                    TipBubble(tip) { host.visible = null }
                }
            }
        }
    }
}

@Composable
internal fun FeatureTip(tip: Tip) {
    val host = LocalTipHost.current ?: return
    val focused = LocalWindowInfo.current.isWindowFocused
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(host, tip, focused) {
        if (!focused || !host.prefs.getBoolean(TIP_SWITCH,true) || host.prefs.contains(tip.name)) return@LaunchedEffect
        delay(450) // Ignore transient screens on the way to a nested editor.
        host.visible = tip
        host.prefs.edit().putBoolean(tip.name,true).apply()
        delay(accessibility?.calculateRecommendedTimeoutMillis(10000L,true,true,true) ?: 10000L)
        if (host.visible == tip) host.visible = null
    }
    DisposableEffect(host, tip, focused) {
        onDispose { if (host.visible == tip) host.visible = null }
    }
}

@Composable private fun TipBubble(tip: Tip, close: () -> Unit) {
    Surface(shape=RoundedCornerShape(22.dp), color=CardPaper, contentColor=Ink, shadowElevation=8.dp) {
        Row(Modifier.widthIn(max=366.dp).fillMaxWidth().padding(start=12.dp,end=4.dp,top=10.dp,bottom=10.dp)
            .semantics { liveRegion=LiveRegionMode.Polite }, verticalAlignment=Alignment.CenterVertically) {
            MemoryCompanion(tip.pose,Modifier.width(60.dp))
            Text(tip.text,Modifier.weight(1f).padding(start=10.dp),style=MaterialTheme.typography.bodyMedium)
            IconButton(close) { JournalIcon(JournalIcons.Close,"关闭提示",Modifier.size(16.dp),tint=SecondaryInk) }
        }
    }
}

@Composable internal fun GuideLibrary(back: () -> Unit, replay: () -> Unit) {
    val prefs = LocalTipHost.current?.prefs ?: LocalContext.current.getSharedPreferences("home-guide",0)
    var enabled by remember { mutableStateOf(prefs.getBoolean(TIP_SWITCH,true)) }
    var expanded by remember { mutableStateOf<Tip?>(null) }
    SummaryPage("使用指引",back) {
        SettingsGroup("首次使用") {
            SettingRow("重看首页指引",symbol=JournalIcons.Calendar,click=replay)
            Row(Modifier.fillMaxWidth().toggleable(enabled,role=Role.Switch) {
                enabled=it
                prefs.edit().putBoolean(TIP_SWITCH,it).apply()
            }.padding(horizontal=16.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("首次打开功能时提示",Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
                JournalToggle(enabled,null)
            }
        }
        for (section in TipGroup.entries) {
            SettingsGroup(section.label) {
                for (item in Tip.entries.filter { it.group == section }) {
                    val open = expanded == item
                    Column(Modifier.fillMaxWidth().clickable(role=Role.Button,
                        onClickLabel=if (open) "收起" else "展开") { expanded=if(open) null else item }
                        .padding(horizontal=16.dp)) {
                        Row(Modifier.heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(item.title,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
                            JournalIcon(JournalIcons.Chevron,null,Modifier.size(16.dp).rotate(if(open)180f else 0f),tint=SecondaryInk)
                        }
                        if (open) Row(Modifier.padding(bottom=14.dp),verticalAlignment=Alignment.CenterVertically) {
                            MemoryCompanion(item.pose,Modifier.width(60.dp))
                            Text(item.text,Modifier.padding(start=12.dp),color=SecondaryInk,style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
