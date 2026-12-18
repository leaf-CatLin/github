package com.github.catlina.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.github.catlina.data.auth.Permission
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.account.AccountsRoute
import com.github.catlina.ui.code.CodeViewerRoute
import com.github.catlina.ui.code.FileTreeRoute
import com.github.catlina.ui.common.NoPermissionDialog
import com.github.catlina.ui.contributors.ContributorsRoute
import com.github.catlina.ui.detail.DetailRoute
import com.github.catlina.ui.home.MyIssuesRoute
import com.github.catlina.ui.home.MyPullsRoute
import com.github.catlina.ui.issues.CreateIssueRoute
import com.github.catlina.ui.issues.IssuesRoute
import com.github.catlina.ui.login.LoginRoute
import com.github.catlina.ui.notifications.NotificationsRoute
import com.github.catlina.ui.profile.ProfileEditRoute
import com.github.catlina.ui.profile.ProfileRoute
import com.github.catlina.ui.issues.PullsRoute
import com.github.catlina.ui.pulls.CreatePullRoute
import com.github.catlina.ui.repo.RepoRoute
import com.github.catlina.ui.repo.RepoSettingsRoute
import com.github.catlina.ui.repos.BranchesRoute
import com.github.catlina.ui.repos.ReposRoute
import com.github.catlina.ui.repos.StarredRoute
import com.github.catlina.ui.search.SearchRoute
import com.github.catlina.ui.settings.SettingsRoute
import com.github.catlina.ui.user.UserProfileRoute

/**
 * 应用导航图。
 *
 * 「无权限」弹窗集中在根节点处理：任何页面调用 `onDenied(permission)` 都会触发
 * 统一的 `AlertDialog("无权限")`（需求①）。
 */
@Composable
fun GitHubNavHost(
    viewModel: AppViewModel,
    navController: NavHostController = rememberNavController(),
) {
    val loggedIn by viewModel.loggedIn.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()

    var deniedPermission by remember { mutableStateOf<Permission?>(null) }
    val onDenied: (Permission) -> Unit = { deniedPermission = it }

    NavHost(
        navController = navController,
        startDestination = if (loggedIn) Routes.REPOS else Routes.LOGIN,
    ) {
        composable(Routes.LOGIN) {
            LoginRoute(viewModel, navController)
        }
        composable(Routes.ACCOUNTS) {
            AccountsRoute(viewModel, navController)
        }
        composable(Routes.SETTINGS) {
            SettingsRoute(viewModel, navController)
        }
        composable(Routes.REPOS) {
            DrawerScaffold(viewModel, navController, Routes.REPOS) { openMenu ->
                ReposRoute(viewModel, navController, onDenied, openMenu)
            }
        }
        composable(Routes.STARRED) {
            StarredRoute(viewModel, navController, onDenied)
        }
        composable(Routes.PROFILE) {
            DrawerScaffold(viewModel, navController, Routes.PROFILE) { openMenu ->
                ProfileRoute(viewModel, navController, openMenu)
            }
        }
        composable(Routes.SEARCH) {
            SearchRoute(viewModel, navController, onDenied)
        }
        composable(Routes.NOTIFICATIONS) {
            DrawerScaffold(viewModel, navController, Routes.NOTIFICATIONS) { openMenu ->
                NotificationsRoute(viewModel, navController, onDenied, openMenu)
            }
        }
        composable(Routes.MY_ISSUES) {
            DrawerScaffold(viewModel, navController, Routes.MY_ISSUES) { openMenu ->
                MyIssuesRoute(viewModel, navController, openMenu)
            }
        }
        composable(Routes.MY_PULLS) {
            DrawerScaffold(viewModel, navController, Routes.MY_PULLS) { openMenu ->
                MyPullsRoute(viewModel, navController, openMenu)
            }
        }
        composable(Routes.PROFILE_EDIT) {
            ProfileEditRoute(viewModel, navController)
        }

        // ------- V3：仓库设置 / 提交 Issue / 提交 PR -------
        composable(
            route = Routes.REPO_SETTINGS,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            RepoSettingsRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repoName = Routes.dec(entry.arguments?.getString("repo")),
            )
        }
        composable(
            route = Routes.ISSUE_CREATE,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            CreateIssueRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
            )
        }
        composable(
            route = Routes.PR_CREATE,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            CreatePullRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
            )
        }

        composable(
            route = Routes.REPO,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            RepoRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repoName = Routes.dec(entry.arguments?.getString("repo")),
                onDenied = onDenied,
            )
        }

        composable(
            route = Routes.BRANCHES,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            BranchesRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
                onDenied = onDenied,
            )
        }

        composable(
            route = Routes.CONTRIBUTORS,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            ContributorsRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repoName = Routes.dec(entry.arguments?.getString("repo")),
            )
        }

        composable(
            route = Routes.USER,
            arguments = listOf(navArgument("login") { type = NavType.StringType }),
        ) { entry ->
            UserProfileRoute(
                viewModel = viewModel,
                navController = navController,
                login = Routes.dec(entry.arguments?.getString("login")),
            )
        }

        composable(
            route = Routes.TREE,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
                navArgument("branch") { type = NavType.StringType },
                navArgument("path") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { entry ->
            FileTreeRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
                branch = Routes.dec(entry.arguments?.getString("branch")),
                path = Routes.dec(entry.arguments?.getString("path")),
                onDenied = onDenied,
            )
        }

        composable(
            route = Routes.FILE,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
                navArgument("branch") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType },
            ),
        ) { entry ->
            CodeViewerRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
                branch = Routes.dec(entry.arguments?.getString("branch")),
                path = Routes.dec(entry.arguments?.getString("path")),
                onDenied = onDenied,
            )
        }

        composable(
            route = Routes.ISSUES,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            IssuesRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
                onDenied = onDenied,
            )
        }

        composable(
            route = Routes.PULLS,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
            ),
        ) { entry ->
            PullsRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
                onDenied = onDenied,
            )
        }

        composable(
            route = Routes.ISSUE_DETAIL,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
                navArgument("number") { type = NavType.IntType },
            ),
        ) { entry ->
            DetailRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
                number = entry.arguments?.getInt("number") ?: 0,
                isPull = false,
                onDenied = onDenied,
            )
        }

        composable(
            route = Routes.PR_DETAIL,
            arguments = listOf(
                navArgument("owner") { type = NavType.StringType },
                navArgument("repo") { type = NavType.StringType },
                navArgument("number") { type = NavType.IntType },
            ),
        ) { entry ->
            DetailRoute(
                viewModel = viewModel,
                navController = navController,
                owner = Routes.dec(entry.arguments?.getString("owner")),
                repo = Routes.dec(entry.arguments?.getString("repo")),
                number = entry.arguments?.getInt("number") ?: 0,
                isPull = true,
                onDenied = onDenied,
            )
        }
    }

    deniedPermission?.let { permission ->
        NoPermissionDialog(permission = permission) { deniedPermission = null }
    }
}
