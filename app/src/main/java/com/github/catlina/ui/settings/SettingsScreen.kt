package com.github.catlina.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.VSpace

/** 设置页：缓存目录 / 缓存统计 / 清理 / 退出登录。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    cacheRoot: String,
    cacheSizeText: String,
    fileCount: Int,
    repoCount: Int,
    tokenFileExists: Boolean,
    accountCount: Int,
    codeWrap: Boolean,
    onCodeWrapChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onClearTemp: () -> Unit,
    onLogout: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    // 底部版本号从安装包读取（与 build.gradle.kts 的 versionName 保持一致）
    val context = LocalContext.current
    val versionName = remember(context) {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "2.0.0"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard("缓存目录") {
                Text(
                    cacheRoot,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                VSpace(6)
                MetaText("缓存位置遵循规格：login/token.json + tmp/{private,rope,user}")
            }

            SectionCard("缓存统计") {
                StatLine("占用空间", cacheSizeText)
                StatLine("文件数量", "$fileCount 个")
                StatLine("仓库数量", "$repoCount 个")
                StatLine("token.json", if (tokenFileExists) "已存在（加密）" else "未创建")
                StatLine("已保存账号", "$accountCount 个")
            }

            SectionCard("自动刷新") {
                Text(
                    "每 60 秒自动重新拉取一次；在下次拉取之前，已缓存的数据永久有效。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            SectionCard("代码查看") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("自动换行", style = MaterialTheme.typography.bodyMedium)
                        MetaText("关闭：整页左右滚动；开启：自动换行")
                    }
                    Switch(
                        checked = codeWrap,
                        onCheckedChange = onCodeWrapChange,
                    )
                }
            }

            OutlinedButton(
                onClick = { confirmClear = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("清理缓存（保留登录态）") }

            OutlinedButton(
                onClick = { confirmLogout = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("退出登录") }

            Spacer(Modifier.height(8.dp))
            MetaText("GitHub 客户端 · 版本 $versionName")
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清理缓存") },
            text = { Text("将删除 tmp/ 下的全部缓存数据，登录态（login/token.json）会保留。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearTemp()
                }) { Text("确认清理") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录") },
            text = { Text("将清除当前激活状态，已保存的 Token 仍保留在账号列表中。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    onLogout()
                }) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            VSpace(8)
            content()
        }
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MetaText(label)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}
