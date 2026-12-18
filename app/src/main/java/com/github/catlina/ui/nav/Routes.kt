package com.github.catlina.ui.nav

/**
 * 全部路由常量与构造函数。
 *
 * 路径参数一律用 [enc] 编码（防 `/` 破坏路由），取出后用 [dec] 解码。
 */
object Routes {

    const val LOGIN = "login"
    const val ACCOUNTS = "accounts"
    const val SETTINGS = "settings"
    const val REPOS = "repos"
    const val STARRED = "starred"
    const val PROFILE = "profile"
    const val SEARCH = "search"
    const val NOTIFICATIONS = "notifications"
    const val MY_ISSUES = "my-issues"
    const val MY_PULLS = "my-pulls"
    const val PROFILE_EDIT = "profile-edit"

    const val REPO = "repo/{owner}/{repo}"
    const val REPO_SETTINGS = "repo-settings/{owner}/{repo}"
    const val ISSUE_CREATE = "issue-new/{owner}/{repo}"
    const val PR_CREATE = "pull-new/{owner}/{repo}"
    const val BRANCHES = "branches/{owner}/{repo}"
    const val CONTRIBUTORS = "contributors/{owner}/{repo}"
    const val USER = "user/{login}"
    const val TREE = "tree/{owner}/{repo}/{branch}?path={path}"
    const val FILE = "file/{owner}/{repo}/{branch}/{path}"
    const val ISSUES = "issues/{owner}/{repo}"
    const val PULLS = "pulls/{owner}/{repo}"
    const val ISSUE_DETAIL = "issue/{owner}/{repo}/{number}"
    const val PR_DETAIL = "pull/{owner}/{repo}/{number}"

    fun repo(owner: String, repo: String) = "repo/${enc(owner)}/${enc(repo)}"
    fun branches(owner: String, repo: String) = "branches/${enc(owner)}/${enc(repo)}"
    fun contributors(owner: String, repo: String) = "contributors/${enc(owner)}/${enc(repo)}"

    /** 任意 GitHub 用户的主页。 */
    fun user(login: String) = "user/${enc(login)}"
    fun issues(owner: String, repo: String) = "issues/${enc(owner)}/${enc(repo)}"
    fun pulls(owner: String, repo: String) = "pulls/${enc(owner)}/${enc(repo)}"
    fun issueDetail(owner: String, repo: String, number: Int) = "issue/${enc(owner)}/${enc(repo)}/$number"
    fun prDetail(owner: String, repo: String, number: Int) = "pull/${enc(owner)}/${enc(repo)}/$number"
    fun issueCreate(owner: String, repo: String) = "issue-new/${enc(owner)}/${enc(repo)}"
    fun prCreate(owner: String, repo: String) = "pull-new/${enc(owner)}/${enc(repo)}"
    fun repoSettings(owner: String, repo: String) = "repo-settings/${enc(owner)}/${enc(repo)}"

    /** 目录浏览：path 为空表示分支根目录（此时不拼 query，避免空值匹配问题）。 */
    fun tree(owner: String, repo: String, branch: String, path: String = ""): String {
        val base = "tree/${enc(owner)}/${enc(repo)}/${enc(branch)}"
        return if (path.isBlank()) base else "$base?path=${enc(path)}"
    }

    /** 单文件查看。 */
    fun file(owner: String, repo: String, branch: String, path: String) =
        "file/${enc(owner)}/${enc(repo)}/${enc(branch)}/${enc(path)}"

    /** 路径段编码：`%` 先转义，再转义 `/`。 */
    fun enc(raw: String): String =
        raw.replace("%", "%25").replace("/", "%2F").replace("?", "%3F").replace("#", "%23")

    fun dec(raw: String?): String =
        (raw ?: "").replace("%2F", "/").replace("%3F", "?").replace("%23", "#").replace("%25", "%")
}
