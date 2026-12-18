package com.github.catlina.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.catlina.data.api.ApiResult
import com.github.catlina.data.api.userMessage
import com.github.catlina.data.auth.AddTokenResult
import com.github.catlina.data.auth.PermissionSet
import com.github.catlina.data.auth.TokenAccount
import com.github.catlina.data.auth.TokenStoreImpl
import com.github.catlina.data.auth.UserInfoEnvelope
import com.github.catlina.data.cache.CacheEntry
import com.github.catlina.data.model.Branch
import com.github.catlina.data.model.Comment
import com.github.catlina.data.model.Contributor
import com.github.catlina.data.model.GitTree
import com.github.catlina.data.model.GitTreeEntry
import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.Notification
import com.github.catlina.data.model.PullRequest
import com.github.catlina.data.model.Repo
import com.github.catlina.data.model.UserInfo
import com.github.catlina.di.AppContainer
import com.github.catlina.ui.common.UiState
import com.github.catlina.ui.search.SearchKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 应用级 ViewModel：登录态、权限、各页面数据。
 *
 * 数据流：网络（[com.github.catlina.data.api.GitHubApi]）成功 -> 写缓存 -> 更新 UI 状态；
 * 网络失败 -> 回退缓存（缓存只要存在就一直有效，符合「下一次拉取之前永久有效」）。
 */
class AppViewModel(private val container: AppContainer) : ViewModel() {

    private val api = container.api
    private val probe = container.scopeProbe
    private val cache = container.cache
    private val store: TokenStoreImpl = container.tokenStore
    private val scheduler = container.scheduler

    // ------------------------------------------------------------ 登录态

    private val _accounts = MutableStateFlow<List<TokenAccount>>(emptyList())
    val accounts: StateFlow<List<TokenAccount>> = _accounts.asStateFlow()

    private val _activeAccount = MutableStateFlow<TokenAccount?>(null)
    val activeAccount: StateFlow<TokenAccount?> = _activeAccount.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionSet.UNRESOLVED)
    val permissions: StateFlow<PermissionSet> = _permissions.asStateFlow()

    private val _loggedIn = MutableStateFlow(false)
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    private val _loginState = MutableStateFlow(UiState<Unit>())
    val loginState: StateFlow<UiState<Unit>> = _loginState.asStateFlow()

    // ------------------------------------------------------------ 用户信息

    private val _profile = MutableStateFlow(UiState<UserInfo>())
    val profile: StateFlow<UiState<UserInfo>> = _profile.asStateFlow()

    // ------------------------------------------------------------ 其他用户主页

    private val _userProfile = MutableStateFlow(UiState<UserInfo>())
    val userProfile: StateFlow<UiState<UserInfo>> = _userProfile.asStateFlow()

    private val _userRepos = MutableStateFlow(UiState<List<Repo>>())
    val userRepos: StateFlow<UiState<List<Repo>>> = _userRepos.asStateFlow()

    /** 按需加载的用户公开信息（贡献者详情页展示简介），key = login。 */
    private val _userInfos = MutableStateFlow<Map<String, UserInfo>>(emptyMap())
    val userInfos: StateFlow<Map<String, UserInfo>> = _userInfos.asStateFlow()

    // ------------------------------------------------------------ 仓库

    private val _repos = MutableStateFlow(UiState<List<Repo>>())
    val repos: StateFlow<UiState<List<Repo>>> = _repos.asStateFlow()

    private val _starred = MutableStateFlow(UiState<List<Repo>>())
    val starred: StateFlow<UiState<List<Repo>>> = _starred.asStateFlow()

    private val _branches = MutableStateFlow(UiState<List<String>>())
    val branches: StateFlow<UiState<List<String>>> = _branches.asStateFlow()

    private val _fileTree = MutableStateFlow(UiState<List<GitTreeEntry>>())
    val fileTree: StateFlow<UiState<List<GitTreeEntry>>> = _fileTree.asStateFlow()

    private val _code = MutableStateFlow(UiState<String>())
    val code: StateFlow<UiState<String>> = _code.asStateFlow()

    /** 仓库 README 内容（默认分支，仓库主页展示）。无 README 时 error 置空字符串语义。 */
    private val _readme = MutableStateFlow(UiState<String>())
    val readme: StateFlow<UiState<String>> = _readme.asStateFlow()

    /** 仓库贡献者列表（仓库主页展示）。 */
    private val _contributors = MutableStateFlow(UiState<List<Contributor>>())
    val contributors: StateFlow<UiState<List<Contributor>>> = _contributors.asStateFlow()

    // ------------------------------------------------------------ Issue / Pull

    private val _issues = MutableStateFlow(UiState<List<Issue>>())
    val issues: StateFlow<UiState<List<Issue>>> = _issues.asStateFlow()

    private val _pullList = MutableStateFlow(UiState<List<PullRequest>>())
    val pullList: StateFlow<UiState<List<PullRequest>>> = _pullList.asStateFlow()

    private val _detail = MutableStateFlow(UiState<DetailData>())
    val detail: StateFlow<UiState<DetailData>> = _detail.asStateFlow()

    // ------------------------------------------------------------ 通知

    private val _notifications = MutableStateFlow(UiState<List<Notification>>())
    val notifications: StateFlow<UiState<List<Notification>>> = _notifications.asStateFlow()

    // ------------------------------------------------------------ 搜索

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    // ------------------------------------------------------------ 设置

    /** 代码查看是否自动换行（默认 false：不换行，超出屏幕左右滚动）。 */
    val codeWrap: StateFlow<Boolean> = container.settings.codeWrap

    fun setCodeWrap(enabled: Boolean) = container.settings.setCodeWrap(enabled)

    // ------------------------------------------------------------ 调度器注册的刷新动作

    private val refreshJobs = LinkedHashMap<String, Job>()
    private var schedulerStarted = false

    init {
        restoreSession()
    }

    // ======================================================================
    // 启动：恢复已保存的账号
    // ======================================================================

    private fun restoreSession() {
        _accounts.value = store.accounts()
        val active = store.activeAccount()
        _activeAccount.value = active
        if (active == null) {
            _loggedIn.value = false
            return
        }
        container.syncApiToken()
        _loggedIn.value = true
        // 先用磁盘里的 INFO.json（离线可用），再后台重新探测刷新
        probe.readEnvelope(active.id)?.let { envelope ->
            _permissions.value = envelope.permissionSet
            _profile.value = _profile.value.withData(envelope.user)
        }
        startScheduler()
        viewModelScope.launch {
            runCatching { probe.probe(active.id, store.tokenOf(active.id).orEmpty()) }
                .getOrNull()
                ?.let { result ->
                    store.updateScopes(active.id, result.permissions.scopes)
                    _permissions.value = result.permissions
                    result.user?.let { _profile.value = _profile.value.withData(it) }
                    _accounts.value = store.accounts()
                }
        }
    }

    // ======================================================================
    // 登录 / 账号
    // ======================================================================

    fun login(rawToken: String, label: String) {
        if (_loginState.value.loading) return
        _loginState.value = _loginState.value.withLoading()
        viewModelScope.launch {
            try {
                when (val added = store.addToken(rawToken, label.ifBlank { null })) {
                    is AddTokenResult.Invalid -> {
                        _loginState.value = _loginState.value.withError(added.reason)
                        return@launch
                    }

                    is AddTokenResult.Duplicate, is AddTokenResult.Ok -> Unit
                }

                val account = store.activeAccount()
                if (account == null) {
                    _loginState.value = _loginState.value.withError("账号保存失败")
                    return@launch
                }
                container.syncApiToken()

                val token = store.tokenOf(account.id).orEmpty()
                val result = probe.probe(account.id, token)
                if (result.error != null && result.user == null) {
                    // Token 无效：回滚本次登录
                    store.remove(account.id)
                    container.syncApiToken()
                    refreshAccountList()
                    _loginState.value = _loginState.value.withError(result.error)
                    return@launch
                }

                store.updateScopes(account.id, result.permissions.scopes)
                refreshAccountList()
                _activeAccount.value = store.activeAccount()
                _permissions.value = result.permissions
                result.user?.let { _profile.value = UiState(data = it) }
                _loggedIn.value = true
                _loginState.value = UiState()
                onAccountChanged()
            } catch (e: Exception) {
                _loginState.value = _loginState.value.withError(e.message ?: "登录失败")
            }
        }
    }

    fun switchAccount(id: String) {
        if (!store.switchTo(id)) return
        container.syncApiToken()
        refreshAccountList()
        val account = store.activeAccount()
        _activeAccount.value = account
        val envelope = account?.let { probe.readEnvelope(it.id) }
        _permissions.value = envelope?.permissionSet ?: PermissionSet.UNRESOLVED
        _profile.value = UiState(data = envelope?.user)
        _loggedIn.value = true
        onAccountChanged()
        account?.let { acc ->
            viewModelScope.launch {
                val result = runCatching { probe.probe(acc.id, store.tokenOf(acc.id).orEmpty()) }.getOrNull() ?: return@launch
                store.updateScopes(acc.id, result.permissions.scopes)
                _permissions.value = result.permissions
                result.user?.let { _profile.value = _profile.value.withData(it) }
                refreshAccountList()
            }
        }
    }

    fun renameAccount(id: String, label: String) {
        store.rename(id, label)
        refreshAccountList()
    }

    fun removeAccount(id: String) {
        val wasActive = store.activeAccount()?.id == id
        store.remove(id)
        refreshAccountList()
        if (wasActive) {
            container.syncApiToken()
            val active = store.activeAccount()
            _activeAccount.value = active
            if (active == null) {
                _loggedIn.value = false
                _permissions.value = PermissionSet.UNRESOLVED
                _profile.value = UiState()
                stopScheduler()
            } else {
                switchAccount(active.id)
            }
        }
    }

    fun logout() {
        store.logout()
        container.syncApiToken()
        refreshAccountList()
        _activeAccount.value = null
        _permissions.value = PermissionSet.UNRESOLVED
        _profile.value = UiState()
        _loggedIn.value = false
        stopScheduler()
    }

    private fun refreshAccountList() {
        _accounts.value = store.accounts()
        _activeAccount.value = store.activeAccount()
    }

    /** 切换账号后：清空上一账号的页面数据并重启调度器。 */
    private fun onAccountChanged() {
        _repos.value = UiState()
        _starred.value = UiState()
        _issues.value = UiState()
        _pullList.value = UiState()
        _branches.value = UiState()
        _fileTree.value = UiState()
        _code.value = UiState()
        _detail.value = UiState()
        _notifications.value = UiState()
        _search.value = SearchState()
        _userProfile.value = UiState()
        _userRepos.value = UiState()
        _userInfos.value = emptyMap()
        userProfileLogin = null
        userInfoInFlight.clear()
        startedRepos = false
        startScheduler()
    }

    // ======================================================================
    // 60s 自动刷新调度
    // ======================================================================

    private fun startScheduler() {
        if (schedulerStarted) {
            scheduler.restartLoop()
        } else {
            schedulerStarted = true
            scheduler.start()
        }
        scheduler.clear()
        registerRefreshers()
    }

    private fun stopScheduler() {
        schedulerStarted = false
        scheduler.stop()
        scheduler.clear()
    }

    /** 注册各页面「静默刷新」动作；每次登录/切号都重新注册，避免闭包引用旧 Token。 */
    private fun registerRefreshers() {
        scheduler.register { if (startedProfile) loadProfile(silent = true) }
        scheduler.register { if (startedRepos) loadRepos(silent = true) }
        scheduler.register { if (startedIssues) loadIssues(silent = true) }
        scheduler.register { if (startedPulls) loadPulls(silent = true) }
    }

    /** 手动刷新（下拉）：绕过缓存直接重拉。 */
    fun refreshAll() {
        viewModelScope.launch { scheduler.refreshNow() }
    }

    // ======================================================================
    // 用户信息
    // ======================================================================

    private var startedProfile = false

    fun loadProfile(silent: Boolean = false) {
        startedProfile = true
        if (!silent) _profile.value = if (_profile.value.data == null) _profile.value.withLoading() else _profile.value.withRefreshing()
        viewModelScope.launch {
            val result = api.getUser()
            when (result) {
                is ApiResult.Success -> {
                    val account = store.activeAccount()
                    val ps = account?.let { probe.readEnvelope(it.id)?.permissionSet }
                    if (ps != null) _permissions.value = ps
                    _profile.value = _profile.value.withData(result.data.data)
                }

                is ApiResult.Unauthorized -> {
                    _profile.value = _profile.value.withError("Token 无效或已过期")
                }

                else -> _profile.value = _profile.value.withError(result.userMessage())
            }
        }
    }

    // ======================================================================
    // 仓库列表
    // ======================================================================

    private var startedRepos = false

    fun loadRepos(silent: Boolean = false) {
        startedRepos = true
        if (!silent) _repos.value = if (_repos.value.data == null) _repos.value.withLoading() else _repos.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.listMyRepos(page = 1, perPage = 100)) {
                is ApiResult.Success -> _repos.value = _repos.value.withData(result.data)
                is ApiResult.NoPermission -> _repos.value = _repos.value.withNoPermission()
                else -> if (_repos.value.data == null) {
                    _repos.value = _repos.value.withError(result.userMessage())
                } else {
                    _repos.value = _repos.value.copy(isRefreshing = false)
                }
            }
        }
    }

    fun loadStarred(silent: Boolean = false) {
        if (!silent) _starred.value = if (_starred.value.data == null) _starred.value.withLoading() else _starred.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.listStarred(page = 1, perPage = 100)) {
                is ApiResult.Success -> _starred.value = _starred.value.withData(result.data)
                is ApiResult.NoPermission -> _starred.value = _starred.value.withNoPermission()
                else -> if (_starred.value.data == null) {
                    _starred.value = _starred.value.withError(result.userMessage())
                } else {
                    _starred.value = _starred.value.copy(isRefreshing = false)
                }
            }
        }
    }

    /**
     * 拉取单个仓库元信息（仓库详情页入口）。
     * 失败返回 null，由调用方决定是显示错误还是回退。
     */
    suspend fun loadRepoDetail(owner: String, repo: String): Repo? =
        when (val result = api.getRepo(owner, repo)) {
            is ApiResult.Success -> result.data
            else -> null
        }

    fun loadBranches(owner: String, repo: String) {
        _branches.value = if (_branches.value.data == null) _branches.value.withLoading() else _branches.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.listBranches(owner, repo)) {
                is ApiResult.Success -> _branches.value =
                    _branches.value.withData(result.data.map { it.name })

                is ApiResult.NoPermission -> if (_branches.value.data == null) {
                    _branches.value = _branches.value.withNoPermission()
                } else {
                    _branches.value = _branches.value.copy(isRefreshing = false)
                }

                else -> if (_branches.value.data == null) {
                    _branches.value = _branches.value.withError(result.userMessage())
                } else {
                    _branches.value = _branches.value.copy(isRefreshing = false)
                }
            }
        }
    }

    private var contributorsRepoKey: String? = null

    /**
     * 拉取仓库全部贡献者（GET /repos/{owner}/{repo}/contributors，分页拉取直到不足一页）。
     *
     * GitHub 该接口最多返回约 500 位贡献者，因此按每页 100 最多翻 [CONTRIBUTORS_MAX_PAGES] 页；
     * 拉到的总数即「总共的贡献者人数」（主页「贡献者（N 人）」用它）。
     * 属于仓库主页的附加信息：失败不阻塞主页；切换仓库时清空上一个仓库的贡献者。
     */
    fun loadContributors(owner: String, repo: String) {
        val key = "$owner/$repo"
        if (contributorsRepoKey != key) {
            contributorsRepoKey = key
            _contributors.value = UiState()
        }
        _contributors.value = if (_contributors.value.data == null) _contributors.value.withLoading() else _contributors.value.withRefreshing()
        viewModelScope.launch {
            val all = mutableListOf<Contributor>()
            var lastResult: ApiResult<List<Contributor>>? = null
            var page = 1
            while (page <= CONTRIBUTORS_MAX_PAGES) {
                val result = api.listContributors(owner, repo, page, CONTRIBUTOR_PAGE_SIZE)
                lastResult = result
                if (result !is ApiResult.Success) break
                all += result.data
                // 不足一页 => 已到最后一页
                if (result.data.size < CONTRIBUTOR_PAGE_SIZE) break
                page++
            }
            when {
                // 成功（即使为空/只成功了一部分页）都按「已拿到全部」处理
                all.isNotEmpty() || lastResult is ApiResult.Success -> _contributors.value =
                    _contributors.value.withData(all)

                lastResult is ApiResult.NoPermission -> if (_contributors.value.data == null) {
                    _contributors.value = _contributors.value.withNoPermission()
                } else {
                    _contributors.value = _contributors.value.copy(isRefreshing = false)
                }

                lastResult != null -> if (_contributors.value.data == null) {
                    _contributors.value = _contributors.value.withError(lastResult.userMessage())
                } else {
                    _contributors.value = _contributors.value.copy(isRefreshing = false)
                }

                else -> _contributors.value = _contributors.value.copy(isRefreshing = false)
            }
        }
    }

    // ======================================================================
    // 其他用户主页（作者 / 贡献者）
    // ======================================================================

    private var userProfileLogin: String? = null
    private val userInfoInFlight = mutableSetOf<String>()

    /** 进入某个用户的主页：切换用户时先清空上一个用户的数据，再加载资料 + 公开仓库。 */
    fun loadUserProfile(login: String) {
        if (login.isBlank()) return
        if (userProfileLogin != login) {
            userProfileLogin = login
            _userProfile.value = UiState()
            _userRepos.value = UiState()
        }
        _userProfile.value = if (_userProfile.value.data == null) _userProfile.value.withLoading() else _userProfile.value.withRefreshing()
        _userRepos.value = if (_userRepos.value.data == null) _userRepos.value.withLoading() else _userRepos.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.getUserByLogin(login)) {
                is ApiResult.Success -> {
                    _userProfile.value = _userProfile.value.withData(result.data)
                    _userInfos.value = _userInfos.value + (login to result.data)
                }

                is ApiResult.Unauthorized -> _userProfile.value = _userProfile.value.withError("Token 无效或已过期")

                else -> if (_userProfile.value.data == null) {
                    _userProfile.value = _userProfile.value.withError(result.userMessage())
                } else {
                    _userProfile.value = _userProfile.value.copy(isRefreshing = false)
                }
            }
        }
        viewModelScope.launch {
            when (val result = api.listUserRepos(login, 1, USER_REPOS_PAGE_SIZE)) {
                is ApiResult.Success -> _userRepos.value = _userRepos.value.withData(result.data)

                is ApiResult.NoPermission -> if (_userRepos.value.data == null) {
                    _userRepos.value = _userRepos.value.withNoPermission()
                } else {
                    _userRepos.value = _userRepos.value.copy(isRefreshing = false)
                }

                else -> if (_userRepos.value.data == null) {
                    _userRepos.value = _userRepos.value.withError(result.userMessage())
                } else {
                    _userRepos.value = _userRepos.value.copy(isRefreshing = false)
                }
            }
        }
    }

    /** 贡献者详情页按需加载简介（GET /users/{login}）：同一 login 成功加载后不再重复请求。 */
    fun loadUserInfo(login: String) {
        if (login.isBlank()) return
        if (_userInfos.value.containsKey(login)) return
        if (!userInfoInFlight.add(login)) return
        viewModelScope.launch {
            when (val result = api.getUserByLogin(login)) {
                is ApiResult.Success -> _userInfos.value = _userInfos.value + (login to result.data)
                // 失败时允许之后重试
                else -> userInfoInFlight.remove(login)
            }
        }
    }

    // ======================================================================
    // 文件树 / 代码
    // ======================================================================

    private var treeJob: Job? = null

    /**
     * 加载整个仓库的文件树（recursive），并落盘到 `code/{branch}/.ghindex.json`。
     *
     * 已缓存时先出缓存（instant），再后台刷新。
     */
    fun loadTree(owner: String, repo: String, branch: String, repoFullName: String, force: Boolean = false) {
        treeJob?.cancel()
        val cached = cache.getBranchIndex(repoFullName, branch)
        if (cached != null) {
            _fileTree.value = _fileTree.value.withData(cached.payload.tree, cached.fetchedAtMs, cached = true)
        } else if (!force) {
            _fileTree.value = _fileTree.value.withLoading()
        } else {
            _fileTree.value = _fileTree.value.withRefreshing()
        }

        treeJob = viewModelScope.launch {
            when (val result = api.getTree(owner, repo, branch)) {
                is ApiResult.Success -> {
                    val tree = result.data
                    cache.putBranchIndex(repoFullName, branch, tree)
                    _fileTree.value = _fileTree.value.withData(tree.tree, System.currentTimeMillis())
                }

                is ApiResult.NoPermission -> if (cached == null) _fileTree.value = _fileTree.value.withNoPermission()
                else -> if (cached == null) _fileTree.value = _fileTree.value.withError(result.userMessage())
            }
        }
    }

    /** 读取单个文件内容：缓存优先，miss 后走 Contents API，并落盘到 `code/{branch}/<path>`。 */
    fun loadCode(owner: String, repo: String, branch: String, repoFullName: String, path: String) {
        val cachedText = cache.readCodeFile(repoFullName, branch, path)
        if (cachedText != null) {
            _code.value = _code.value.withData(cachedText)
        } else {
            _code.value = _code.value.withLoading()
        }
        viewModelScope.launch {
            val result = api.getContents(owner, repo, path, branch)
            when (result) {
                is ApiResult.Success -> {
                    val entry = result.data.firstOrNull()
                    if (entry == null) {
                        if (cachedText == null) _code.value = _code.value.withError("文件不存在")
                        return@launch
                    }
                    if (entry.size > 1024L * 1024L) {
                        _code.value = _code.value.withError("二进制文件或大于 1MB，不预览")
                        return@launch
                    }
                    val decoded = decodeContent(entry.content, entry.encoding)
                    if (decoded == null) {
                        _code.value = _code.value.withError("二进制文件，不预览")
                        return@launch
                    }
                    cache.saveCodeText(repoFullName, branch, path, decoded)
                    _code.value = _code.value.withData(decoded)
                }

                is ApiResult.NoPermission -> if (cachedText == null) _code.value = _code.value.withNoPermission()
                else -> if (cachedText == null) _code.value = _code.value.withError(result.userMessage())
            }
        }
    }

    /**
     * 读取仓库 README（默认分支）：缓存优先（`code/{branch}/README.md`），
     * miss 后走 Contents API；404（无 README）不视为错误。
     */
    fun loadReadme(owner: String, repo: String, branch: String, repoFullName: String) {
        val cached = cache.readCodeFile(repoFullName, branch, "README.md")
        if (cached != null) {
            _readme.value = _readme.value.withData(cached)
        } else {
            _readme.value = _readme.value.withLoading()
        }
        viewModelScope.launch {
            val result = api.getContents(owner, repo, "README.md", branch)
            when (result) {
                is ApiResult.Success -> {
                    val entry = result.data.firstOrNull()
                    if (entry == null) {
                        if (cached == null) _readme.value = _readme.value.withData("")
                        return@launch
                    }
                    if (entry.size > 1024L * 1024L) {
                        if (cached == null) _readme.value = _readme.value.withData("")
                        return@launch
                    }
                    val decoded = decodeContent(entry.content, entry.encoding)
                    if (decoded == null) {
                        if (cached == null) _readme.value = _readme.value.withData("")
                        return@launch
                    }
                    cache.saveCodeText(repoFullName, branch, "README.md", decoded)
                    _readme.value = _readme.value.withData(decoded)
                }

                is ApiResult.NoPermission -> if (cached == null) _readme.value = _readme.value.withNoPermission()
                else -> if (cached == null) {
                    val is404 = (result as? ApiResult.HttpError)?.code == 404
                    if (is404) _readme.value = _readme.value.withData("") else _readme.value = _readme.value.withError(result.userMessage())
                }
            }
        }
    }

    private fun decodeContent(content: String?, encoding: String?): String? {
        if (content == null) return null
        if (encoding != "base64") return content
        return try {
            val bytes = android.util.Base64.decode(content.replace("\n", "").replace("\r", ""), android.util.Base64.DEFAULT)
            val text = String(bytes, Charsets.UTF_8)
            // 粗判二进制：含 NUL
            if (text.contains('\u0000')) null else text
        } catch (e: Exception) {
            null
        }
    }

    // ======================================================================
    // Issue / Pull 列表
    // ======================================================================

    private var startedIssues = false
    private var currentIssueQuery: Triple<String, String, String>? = null

    fun loadIssues(
        owner: String,
        repo: String,
        repoFullName: String,
        state: String,
        silent: Boolean = false,
        forceRefresh: Boolean = false,
    ) {
        startedIssues = true
        currentIssueQuery = Triple(owner, repoFullName, state)
        if (!silent) {
            _issues.value = if (_issues.value.data == null) _issues.value.withLoading()
            else _issues.value.withRefreshing()
        } else if (forceRefresh) {
            _issues.value = _issues.value.withRefreshing()
        }
        viewModelScope.launch {
            when (val result = api.listIssues(owner, repo, state, 1, 100)) {
                is ApiResult.Success -> {
                    // Issue 列表接口会把 PR 也返回，这里按用户预期过滤掉 PR
                    val list = result.data.filter { !it.isPullRequest }
                    list.forEach { cache.putIssue(repoFullName, it) }
                    _issues.value = _issues.value.withData(list, System.currentTimeMillis())
                }

                is ApiResult.NoPermission -> if (_issues.value.data == null) _issues.value = _issues.value.withNoPermission()
                else -> if (_issues.value.data == null) {
                    _issues.value = _issues.value.withError(result.userMessage())
                } else {
                    _issues.value = _issues.value.copy(isRefreshing = false)
                }
            }
        }
    }

    private fun loadIssues(silent: Boolean = false) {
        val q = currentIssueQuery ?: return
        loadIssues(q.first, q.second.substringBefore('/'), q.second, q.third, silent)
    }

    private var startedPulls = false
    private var currentPullQuery: Triple<String, String, String>? = null

    fun loadPulls(
        owner: String,
        repo: String,
        repoFullName: String,
        state: String,
        silent: Boolean = false,
        forceRefresh: Boolean = false,
    ) {
        startedPulls = true
        currentPullQuery = Triple(owner, repoFullName, state)
        if (!silent) {
            _pullList.value = if (_pullList.value.data == null) _pullList.value.withLoading()
            else _pullList.value.withRefreshing()
        } else if (forceRefresh) {
            _pullList.value = _pullList.value.withRefreshing()
        }
        viewModelScope.launch {
            when (val result = api.listPulls(owner, repo, state, 1, 100)) {
                is ApiResult.Success -> {
                    result.data.forEach { cache.putPull(repoFullName, it) }
                    _pullList.value = _pullList.value.withData(result.data, System.currentTimeMillis())
                }

                is ApiResult.NoPermission -> if (_pullList.value.data == null) _pullList.value = _pullList.value.withNoPermission()
                else -> if (_pullList.value.data == null) {
                    _pullList.value = _pullList.value.withError(result.userMessage())
                } else {
                    _pullList.value = _pullList.value.copy(isRefreshing = false)
                }
            }
        }
    }

    private fun loadPulls(silent: Boolean = false) {
        val q = currentPullQuery ?: return
        loadPulls(q.first, q.second.substringBefore('/'), q.second, q.third, silent)
    }

    // ======================================================================
    // 详情（Issue / PR）
    // ======================================================================

    fun loadIssueDetail(owner: String, repo: String, repoFullName: String, number: Int) {
        val cached = cache.getIssue(repoFullName, number)
        if (cached != null) {
            _detail.value = _detail.value.withData(DetailData(issue = cached.payload), cached.fetchedAtMs, cached = true)
        } else {
            _detail.value = _detail.value.withLoading()
        }
        viewModelScope.launch {
            val issueResult = api.getIssue(owner, repo, number)
            val commentsResult = api.listIssueComments(owner, repo, number)
            when (issueResult) {
                is ApiResult.Success -> {
                    cache.putIssue(repoFullName, issueResult.data)
                    _detail.value = _detail.value.withData(
                        DetailData(
                            issue = issueResult.data,
                            comments = commentsResult.dataOrNull().orEmpty(),
                        ),
                        System.currentTimeMillis(),
                    )
                }

                is ApiResult.NoPermission -> if (cached == null) _detail.value = _detail.value.withNoPermission()
                else -> if (cached == null) _detail.value = _detail.value.withError(issueResult.userMessage())
            }
        }
    }

    fun loadPullDetail(owner: String, repo: String, repoFullName: String, number: Int) {
        val cached = cache.getPull(repoFullName, number)
        if (cached != null) {
            _detail.value = _detail.value.withData(DetailData(pull = cached.payload), cached.fetchedAtMs, cached = true)
        } else {
            _detail.value = _detail.value.withLoading()
        }
        viewModelScope.launch {
            val prResult = api.getPull(owner, repo, number)
            val commentsResult = api.listPullComments(owner, repo, number)
            when (prResult) {
                is ApiResult.Success -> {
                    cache.putPull(repoFullName, prResult.data)
                    _detail.value = _detail.value.withData(
                        DetailData(
                            pull = prResult.data,
                            comments = commentsResult.dataOrNull().orEmpty(),
                        ),
                        System.currentTimeMillis(),
                    )
                }

                is ApiResult.NoPermission -> if (cached == null) _detail.value = _detail.value.withNoPermission()
                else -> if (cached == null) _detail.value = _detail.value.withError(prResult.userMessage())
            }
        }
    }

    fun clearDetail() {
        _detail.value = UiState()
    }

    fun clearCode() {
        _code.value = UiState()
    }

    fun clearTree() {
        _fileTree.value = UiState()
    }

    fun clearBranches() {
        _branches.value = UiState()
    }

    // ======================================================================
    // 通知
    // ======================================================================

    fun loadNotifications(forceRefresh: Boolean = false) {
        _notifications.value = if (_notifications.value.data == null) {
            _notifications.value.withLoading()
        } else {
            _notifications.value.withRefreshing()
        }
        viewModelScope.launch {
            when (val result = api.listNotifications()) {
                is ApiResult.Success -> _notifications.value = _notifications.value.withData(result.data)
                is ApiResult.NoPermission -> _notifications.value = _notifications.value.withNoPermission()
                else -> if (_notifications.value.data == null) {
                    _notifications.value = _notifications.value.withError(result.userMessage())
                } else {
                    _notifications.value = _notifications.value.copy(isRefreshing = false)
                }
            }
        }
    }

    // ======================================================================
    // 搜索
    // ======================================================================

    fun setSearchQuery(query: String) {
        _search.value = _search.value.copy(query = query)
    }

    fun setSearchKind(kind: SearchKind) {
        _search.value = _search.value.copy(kind = kind, repos = null, issues = null, users = null)
    }

    fun runSearch() {
        val state = _search.value
        if (state.query.isBlank()) return
        _search.value = state.copy(loading = true, error = null)
        viewModelScope.launch {
            when (state.kind) {
                SearchKind.REPOS -> when (val r = api.searchRepos(state.query)) {
                    is ApiResult.Success -> _search.value = _search.value.copy(loading = false, repos = r.data.items)
                    is ApiResult.NoPermission -> _search.value = _search.value.copy(loading = false, noPermission = true, error = "无权限")
                    else -> _search.value = _search.value.copy(loading = false, error = r.userMessage())
                }

                SearchKind.ISSUES -> when (val r = api.searchIssues(state.query)) {
                    is ApiResult.Success -> _search.value = _search.value.copy(loading = false, issues = r.data.items)
                    is ApiResult.NoPermission -> _search.value = _search.value.copy(loading = false, noPermission = true, error = "无权限")
                    else -> _search.value = _search.value.copy(loading = false, error = r.userMessage())
                }

                SearchKind.USERS -> when (val r = api.searchUsers(state.query)) {
                    is ApiResult.Success -> _search.value = _search.value.copy(loading = false, users = r.data.items)
                    is ApiResult.NoPermission -> _search.value = _search.value.copy(loading = false, noPermission = true, error = "无权限")
                    else -> _search.value = _search.value.copy(loading = false, error = r.userMessage())
                }
            }
        }
    }

    /** 缓存统计（设置页展示）。 */
    fun cacheRootPath(): String = container.filesDir.absolutePath

    /** 统计 tmp/ 下的真实占用、文件数、仓库数，以及 login/token.json 是否存在。 */
    fun cacheStats(): CacheStats {
        val root = container.filesDir
        val tmp = java.io.File(root, "tmp")
        var totalBytes = 0L
        var fileCount = 0
        val repos = LinkedHashSet<String>()

        fun walk(dir: java.io.File) {
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    walk(child)
                } else {
                    totalBytes += child.length()
                    fileCount++
                }
            }
        }
        if (tmp.isDirectory) walk(tmp)

        // tmp/{private/{Token_ID}/writer,rope}/writer/{repo} —— 第 3 或 4 层目录即仓库名
        for (zone in listOf("private", "rope")) {
            val zoneDir = java.io.File(tmp, zone)
            if (!zoneDir.isDirectory) continue
            val tokenDirs = if (zone == "private") (zoneDir.listFiles() ?: emptyArray()) else arrayOf(zoneDir)
            for (tokenDir in tokenDirs) {
                val writerDir = java.io.File(tokenDir, "writer")
                if (!writerDir.isDirectory) continue
                writerDir.listFiles()?.forEach { repos.add(it.name) }
            }
        }

        val tokenFile = java.io.File(java.io.File(root, "login"), "token.json")
        return CacheStats(
            totalBytes = totalBytes,
            fileCount = fileCount,
            repoCount = repos.size,
            tokenFileExists = tokenFile.isFile,
        )
    }

    /** 清 tmp/，保留 login/token.json。 */
    fun clearTempCache() {
        cache.clearAll()
        _repos.value = UiState()
        _starred.value = UiState()
        _issues.value = UiState()
        _pullList.value = UiState()
        _branches.value = UiState()
        _fileTree.value = UiState()
        _code.value = UiState()
        _detail.value = UiState()
    }

    override fun onCleared() {
        super.onCleared()
        scheduler.stop()
    }

    private companion object {
        /** 贡献者接口每页数量（GitHub 上限 100）。 */
        const val CONTRIBUTOR_PAGE_SIZE = 100

        /** 贡献者最多翻页数：GitHub 该接口约返回前 500 位贡献者。 */
        const val CONTRIBUTORS_MAX_PAGES = 5

        /** 用户主页公开仓库第一页数量。 */
        const val USER_REPOS_PAGE_SIZE = 100
    }
}

/** Issue / PR 详情页的数据包。 */
data class DetailData(
    val issue: Issue? = null,
    val pull: PullRequest? = null,
    val comments: List<Comment> = emptyList(),
)

/** 搜索页状态。 */
data class SearchState(
    val query: String = "",
    val kind: SearchKind = SearchKind.REPOS,
    val repos: List<Repo>? = null,
    val issues: List<Issue>? = null,
    val users: List<UserInfo>? = null,
    val loading: Boolean = false,
    val noPermission: Boolean = false,
    val error: String? = null,
)

/** 缓存统计结果（设置页展示）。 */
data class CacheStats(
    val totalBytes: Long = 0L,
    val fileCount: Int = 0,
    val repoCount: Int = 0,
    val tokenFileExists: Boolean = false,
)
