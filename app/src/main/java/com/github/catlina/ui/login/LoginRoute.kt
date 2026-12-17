package com.github.catlina.ui.login

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.nav.Routes

/** 登录页路由。 */
@Composable
fun LoginRoute(viewModel: AppViewModel, navController: NavHostController) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val loginState by viewModel.loginState.collectAsStateWithLifecycle()
    val loggedIn by viewModel.loggedIn.collectAsStateWithLifecycle()

    // 登录成功后跳到仓库列表
    LaunchedEffect(loggedIn) {
        if (loggedIn) {
            navController.navigate(Routes.REPOS) {
                popUpTo(Routes.LOGIN) { inclusive = true }
            }
        }
    }

    LoginScreen(
        isSubmitting = loginState.loading,
        errorMessage = loginState.error,
        savedAccountCount = accounts.size,
        onLogin = { token, label -> viewModel.login(token, label) },
        onOpenAccounts = { navController.navigate(Routes.ACCOUNTS) },
        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
    )
}
