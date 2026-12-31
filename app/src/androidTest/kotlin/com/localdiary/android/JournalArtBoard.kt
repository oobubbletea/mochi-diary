package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*

@Composable internal fun JournalArtBoard(){
    val icons=with(JournalIcons){listOf(
        Diary to "日记", Thoughts to "评论", Conversation to "对话", Photo to "照片", Video to "视频",
        Audio to "音频", Microphone to "录音", Pin to "地点", Person to "我的", Search to "搜索",
        ListView to "列表", Statistics to "统计", Filter to "筛选", Calendar to "日历", Meal to "吃饭",
        Cup to "饮品", Store to "店铺", Pencil to "书写", Heart to "喜欢", Envelope to "信件",
        Folder to "文件", Stack to "专题", Bookmark to "收藏", Trash to "删除", Clock to "时间",
        Smile to "心情", Settings to "设置", Download to "导出", Share to "分享", Reset to "重置",
        Back to "返回", Forward to "前进", Chevron to "展开", More to "更多", Play to "播放",
        Pause to "暂停", Plus to "添加", NewRecord to "新建", Send to "发送", Close to "关闭",
        Check to "确认"
    )}
    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Text("日记里的小图标",Modifier.padding(start=6.dp),style=MaterialTheme.typography.titleLarge)
        for(group in icons.groupBy{it.first.name.startsWith("Journal/")}.values)PanelCard {
            Column(Modifier.padding(horizontal=8.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                for(row in group.chunked(5))Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    for((icon,label) in row)Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        JournalIcon(icon,null,Modifier.size(30.dp),tint=Ink)
                        Text(label,style=MaterialTheme.typography.bodySmall,color=SecondaryInk)
                    }
                    if(row.size<5)Spacer(Modifier.weight((5-row.size).toFloat()))
                }
            }
        }
    }
}

