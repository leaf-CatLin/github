package com.github.catlina.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.CacheStats
import com.github.catlina.ui.nav.Routes

/** 设置页路由：统计缓存真实占用。 */
@Composable
fun SettingsRoute(viewModel: AppViewModel, navController: NavHostController) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val codeWrap by viewModel.codeWrap.collectAsStateWithLifecycle()
    var stats by remember { mutableStateOf(CacheStats()) }

    fun reload() {
        stats = viewModel.cacheStats()
    }

    LaunchedEffect(Unit) { reload() }

    SettingsScreen(
        cacheRoot = viewModel.cacheRootPath(),
        cacheSizeText = formatSize(stats.totalBytes),
        fileCount = stats.fileCount,
        repoCount = stats.repoCount,
        tokenFileExists = stats.tokenFileExists,
        accountCount = accounts.size,
        codeWrap = codeWrap,
        onCodeWrapChange = { viewModel.setCodeWrap(it) },
        onBack = { navController.popBackStack() },
        onClearTemp = {
            viewModel.clearTempCache()
            reload()
        },
        onLogout = {
            viewModel.logout()
            navController.navigate(Routes.LOGIN) {
                popUpTo(0) { inclusive = true }
            }
        },
    )
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format("%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format("%.2f MB", bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> String.format("%.1f KB", bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}
