package com.localdiary.android

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.map

@Composable internal fun BackupPage(reviewDrafts:(()->Unit)?=null, openRecord:(String,Boolean)->Unit, back:()->Unit) {
    val app = LocalContext.current.applicationContext as DiaryApplication
    var visitId by rememberSaveable { mutableStateOf<String?>(null) }
    var parent by rememberSaveable { mutableStateOf<String?>(null) }
    var version by rememberSaveable { mutableStateOf<Long?>(null) }
    val visit = visitId
    if (visit != null) {
        VisitScreen(app, visit) { visitId=null }
        return
    }
    val diary = parent
    if (diary != null && version != null) {
        val entry by remember(diary) { app.database.diaries().watchActive(diary).map { listOfNotNull(it) } }
            .collectAsState(null)
        val active = entry?.singleOrNull()
        fun closeVersion() { parent=null; version=null }
        if (active != null) VersionPages(app.database,active,app.photos,version,::closeVersion)
        else {
            PanelHeading("历史版本",::closeVersion)
            if (entry != null) LaunchedEffect(diary) { closeVersion() }
        }
        return
    }
    FeatureTip(Tip.Backup)
    PanelHeading("备份与恢复",back)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)){
        BackupControls(reviewDrafts) { gap ->
            when (gap.kind) {
                OriginalKind.Visit -> visitId = gap.id
                OriginalKind.Version -> { parent = gap.id; version = gap.savedAt }
                OriginalKind.Thought, OriginalKind.Food -> openRecord(gap.id,false)
                OriginalKind.Diary -> openRecord(gap.id,true)
                else -> Unit
            }
        }
    }
}

@Composable internal fun BackupPanel(estimate:BackupEstimate?,last:String,changes:String,
    progress:BackupProgress?,busy:Boolean,completed:Boolean=false,reviewDrafts:(()->Unit)?=null,
    openOriginal:((OriginalGap)->Unit)?=null, recheck:()->Unit={}, export:()->Unit) {
    val originals=estimate?.originals
    var show by rememberSaveable { mutableStateOf(false) }
    if(show && originals!=null && !busy) OriginalGapList(originals,{ show=false },{ show=false;recheck() },openOriginal)
    val gaps=draftGaps(estimate?.missing?:0,estimate?.unreadable?:0)
    val bytes=estimate?.bytes
    val phase=when {
        progress==null && originals!=null -> "完整备份暂不可用"
        progress==null -> "预计备份大小"
        progress.verifying -> "正在回读校验"
        else -> "正在写入备份"
    }
    PanelCard {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp).padding(top=12.dp,bottom=17.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f).padding(vertical=6.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    QuietText(phase)
                    val amount=progress?.bytes?:bytes
                    if(progress==null && originals!=null) Text("${originals.files} 个附件缺失",style=MaterialTheme.typography.titleMedium)
                    else if(amount==null || amount<0)Text(if(amount==null)"正在估算…" else "暂时无法估算",style=MaterialTheme.typography.titleMedium)
                    else Text(amount.space(),style=MaterialTheme.typography.headlineSmall)
                    Text(changes,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                }
                MemoryCompanion(when {
                    progress?.verifying==true -> Pose.Check
                    originals!=null -> Pose.Lookup
                    completed -> Pose.SealBox
                    else -> Pose.Archive
                },Modifier.width(100.dp))
            }
            if(progress!=null) {
                val bar=Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)
                if(progress.total>0L)LinearProgressIndicator(progress={progress.fraction},modifier=bar,color=Ink,trackColor=Paper)
                else LinearProgressIndicator(bar,color=Ink,trackColor=Paper)
            } else {
                PanelRule(0)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    JournalIcon(JournalIcons.Clock,null,Modifier.size(15.dp),tint=SecondaryInk)
                    QuietText(last)
                }
                if(gaps.isNotEmpty())MissingNote("有 $gaps 无法读取", (estimate?.unreadable ?: 0)>0, if(busy)null else reviewDrafts)
            }
            val percent=if(progress!=null && progress.total>0L)"  "+(progress.fraction*100).toInt()
                .coerceAtMost(if(progress.verifying)100 else 99)+"%" else ""
            when {
                progress!=null -> PanelButton(phase+percent, JournalIcons.Download, false) {}
                originals!=null -> PanelButton("查看缺失位置", JournalIcons.Folder, !busy) { show=true }
                estimate!=null && estimate.bytes<0 -> PanelButton("重新检查", JournalIcons.Check, !busy, recheck)
                else -> PanelButton(if(gaps.isNotEmpty()) "导出可用内容" else "导出完整备份",
                    JournalIcons.Download,enabled=!busy && estimate!=null,onClick=export)
            }
        }
    }
}

@Composable private fun OriginalGapList(gaps:OriginalGaps, back:()->Unit, recheck:()->Unit, open:((OriginalGap)->Unit)?) {
    PanelPage("缺失位置",back,actions={ TextButton(recheck) { Text("重新检查") } }) {
        LazyColumn(contentPadding=PaddingValues(horizontal=6.dp,vertical=8.dp)) {
            collectionTimeline(gaps.rows, { "${it.kind}/${it.savedAt}/${it.id}" }, { it.day },
                dayHeading={ day -> Text(day.format(fullDateFormat), Modifier.padding(top=14.dp,bottom=10.dp),
                    style=MaterialTheme.typography.titleSmall) }) { row ->
                val link = open!=null && row.canOpen
                Row(Modifier.fillMaxWidth().clip(journalFieldShape)
                    .then(if(link)Modifier.clickable { back(); open?.invoke(row) } else Modifier)
                    .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(row.label,style=MaterialTheme.typography.bodyLarge)
                        QuietText(row.detail)
                    }
                    if(link) JournalIcon(JournalIcons.Chevron,null,Modifier.size(18.dp).rotate(-90f),tint=SecondaryInk)
                }
            }
        }
    }
}

@Composable internal fun MissingNote(note:String, unreadable:Boolean, onClick:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().clip(journalFieldShape).background(Color(0xfffbf4ec))
        .then(if(onClick==null) Modifier else Modifier.clickable(onClick=onClick).heightIn(min=48.dp))
        .padding(horizontal=13.dp,vertical=11.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        val tone=Color(0xff895939)
        JournalIcon(if(unreadable)JournalIcons.Pencil else JournalIcons.Photo,null,Modifier.size(17.dp),tint=tone)
        Text(note,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=tone)
        if(onClick!=null) Text("查看草稿",style=MaterialTheme.typography.labelLarge,color=tone)
    }
}

@Composable internal fun MissingDraftSheet(count:Int,back:()->Unit,unreadable:Int=0,export:()->Unit) {
    PanelSheet(if(unreadable>0)"部分草稿无法读取" else "部分附件缺失",back,actions={TextButton(back){Text("取消")}}){
        PanelCard {
            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("有 ${draftGaps(count,unreadable)}\n暂时无法读取",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    MemoryCompanion(Pose.Lookup,Modifier.width(86.dp))
                }
                Text(if(unreadable>0)"无法读取的草稿和其中的对话会一起跳过。本机保留原件，完整备份日期不变。"
                    else "仍可导出草稿文字和其余内容。本机原草稿会保留，完整备份日期也会保持不变。",
                    style=MaterialTheme.typography.bodyMedium,color=SecondaryInk)
                PanelButton("导出可用内容",JournalIcons.Download,onClick=export)
            }
        }
    }
}

@Composable internal fun BackupScopeSheet(close:()->Unit) {
    PanelSheet("备份范围",close,actions={ConfirmAction("完成",onClick=close)}){
        PanelCard {
            PanelSection("会随你换机")
            PanelOption("日记、碎碎念和吃喝","附件、评论、历史版本和草稿",JournalIcons.Diary)
            PanelRule(65)
            PanelOption("人物和生活记录","身体情况、就医与报告、生日和纪念日",JournalIcons.Person)
            PanelRule(65)
            PanelOption("收藏和专题","想做的小事、信件、封面等",JournalIcons.Bookmark)
            PanelRule(65)
            PanelOption("偏好与自定义图案（可选）","写作日期、阅读位置、店铺图案和城市邮戳",JournalIcons.Settings)
        }
        PanelCard {
            PanelSection("不随备份迁移")
            PanelOption("最近删除和离线地图","步数、热量和睡眠由健康数据中心提供",JournalIcons.Pin)
        }
        Text("备份文件未加密，请妥善保管。",Modifier.padding(horizontal=8.dp),
            style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
    }
}

@Composable internal fun AnnualExportSheet(year:Int,close:()->Unit,choose:(Boolean)->Unit){
    PanelSheet("导出全年日记",close){
        PanelCard {
            Row(Modifier.padding(start=18.dp,end=14.dp,top=10.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text("${year} 年日记",style=MaterialTheme.typography.titleMedium)
                    QuietText("选择保存格式")
                }
                MemoryCompanion(Pose.Books,Modifier.width(90.dp))
            }
            PanelRule()
            PanelOption("日记册 PDF","",JournalIcons.Diary){choose(true)}
            PanelRule(65)
            PanelOption("Markdown 压缩包","含原始附件",JournalIcons.Folder){choose(false)}
        }
        Text("换手机时，请在「我的」中导出完整备份。",Modifier.padding(horizontal=8.dp),
            style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
    }
}

