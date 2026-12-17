package com.github.catlina.ui.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.login.AccountsScreen
import com.github.catlina.ui.nav.Routes

/** 账号管理路由：多 Token 切换登录（需求②）。 */
@Composable
fun AccountsRoute(viewModel: AppViewModel, navController: NavHostController) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val active by viewModel.activeAccount.collectAsStateWithLifecycle()
    val loggedIn by viewModel.loggedIn.collectAsStateWithLifecycle()

    AccountsScreen(
        accounts = accounts,
        activeId = active?.id,
        onBack = { navController.popBackStack() },
        onAdd = { navController.navigate(Routes.LOGIN) },
        onSwitch = { id ->
            viewModel.switchAccount(id)
            if (navController.previousBackStackEntry != null) navController.popBackStack()
        },
        onRename = { id, label -> viewModel.renameAccount(id, label) },
        onDelete = { id -> viewModel.removeAccount(id) },
    )

    // 删到没有账号时回登录页
    LaunchedEffect(loggedIn, accounts.size) {
        if (!loggedIn && accounts.isEmpty()) {
            navController.navigate(Routes.LOGIN) {
                popUpTo(0) { inclusive = true }
            }
        }
    }
}
