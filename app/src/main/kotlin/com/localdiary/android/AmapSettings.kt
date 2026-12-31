package com.localdiary.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun AmapSettingsRow() {
    val keys = (LocalContext.current.applicationContext as DiaryApplication).amapKeys
    var open by rememberSaveable { mutableStateOf(false) }
    val status = when {
        keys.unreadable -> "请重新填写密钥"
        keys.android.isNotEmpty() && keys.web.isNotEmpty() -> "已填写地图和地点搜索密钥"
        keys.android.isNotEmpty() -> "已填写地图密钥"
        keys.web.isNotEmpty() -> "已填写地点搜索密钥"
        else -> "设置地图和地点搜索密钥"
    }
    SettingRow("高德地图", status, symbol = JournalIcons.Pin) { open = true }
    if (open) AmapSettings({ open = false }) { open = false }
}

@Composable
internal fun AmapSettings(close: () -> Unit, saved: () -> Unit) {
    val keys = (LocalContext.current.applicationContext as DiaryApplication).amapKeys
    // Keep drafts out of saved instance state. Only the explicit checkmark commits changes.
    var android by remember { mutableStateOf(keys.android) }
    var web by remember { mutableStateOf(keys.web) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val duplicate = android.isNotBlank() && android == web
    val valid = validMapKey(android) && validMapKey(web) && !duplicate
    val changed = android != keys.android || web != keys.web || keys.unreadable
    PanelPage("高德地图", close, enabled = !busy, actions = {
        ConfirmAction("保存高德设置", enabled = !busy && valid && changed) {
            busy = true
            scope.launch {
                val success = withContext(Dispatchers.IO) { keys.save(android, web) }
                busy = false
                if (success) saved() else error = true
            }
        }
    }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            KeyCard(true, android, !busy) { android = it; error = false }
            KeyCard(false, web, !busy) { web = it; error = false }
            val issue = when {
                duplicate -> "两个平台需要分别申请不同的 Key"
                error -> "未能保存，请解锁设备后重试"
                keys.unreadable -> "无法读取原来的密钥，请重新填写"
                else -> null
            }
            if (issue != null) Text(issue, Modifier.padding(horizontal = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            val hint = if (BuildConfig.PERSONAL_AMAP_ANDROID.isNotEmpty())
                "自用版已内置高德密钥，请勿转发安装包。可分别修改或清空，点右上角保存后生效。"
            else "两项可分开填写。密钥加密保存在这台设备上，不随日记备份迁移。清空后点右上角保存即可移除。"
            Text(hint,
                Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
        }
    }
}

@Composable
private fun KeyCard(map: Boolean, value: String, enabled: Boolean, change: (String) -> Unit) {
    val title = if (map) "Android 平台 Key" else "Web 服务 Key"
    PanelCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                JournalIcon(if (map) JournalIcons.Pin else JournalIcons.Search, null, Modifier.size(21.dp))
                Text(if (map) "在线地图" else "地点搜索与识别", style = MaterialTheme.typography.titleSmall)
            }
            Text(if (map) "在地图页切换到高德地图，查看街道和周边场所。"
                else "搜索时向高德发送地点关键词，联网识别地点时发送坐标。",
                style = MaterialTheme.typography.bodySmall, color = SecondaryInk)
            TextField(value, { change(it.trim()) }, Modifier.fillMaxWidth(), singleLine = true,
                enabled = enabled, label = { Text(title) }, shape = journalFieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                colors = journalFieldColors(), visualTransformation = PasswordVisualTransformation(),
                isError = !validMapKey(value),
                trailingIcon = if (value.isEmpty()) null else ({
                    IconButton({ change("") }, enabled = enabled) {
                        JournalIcon(JournalIcons.Close, "清空$title", Modifier.size(18.dp))
                    }
                }))
            if (!validMapKey(value)) Text("请输入 32 位十六进制 Key", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
    }
}
