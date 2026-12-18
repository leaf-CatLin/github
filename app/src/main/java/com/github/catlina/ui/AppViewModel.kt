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
import kotlinx.coroutines.delay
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

    // ------------------------------------------------------------ V3：写操作 / 全局列表

    /** 当前仓库是否已 Star / Watch（null = 未知）。 */
    private val _repoStarred = MutableStateFlow<Boolean?>(null)
    val repoStarred: StateFlow<Boolean?> = _repoStarred.asStateFlow()
    private val _repoWatching = MutableStateFlow<Boolean?>(null)
    val repoWatching: StateFlow<Boolean?> = _repoWatching.asStateFlow()

    /** 全局「议题」列表（involves:@me 的 open issue）。 */
    private val _myIssues = MutableStateFlow(UiState<List<Issue>>())
    val myIssues: StateFlow<UiState<List<Issue>>> = _myIssues.asStateFlow()

    /** 全局「拉取请求」列表（involves:@me 的 open PR）。 */
    private val _myPulls = MutableStateFlow(UiState<List<Issue>>())
    val myPulls: StateFlow<UiState<List<Issue>>> = _myPulls.asStateFlow()

    /** 个人主页 README（`{login}/{login}` 仓库的 README.md）。 */
    private val _profileReadme = MutableStateFlow(UiState<String>())
    val profileReadme: StateFlow<UiState<String>> = _profileReadme.asStateFlow()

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
        _repoStarred.value = null
        _repoWatching.value = null
        repoActionsKey = null
        _myIssues.value = UiState()
        _myPulls.value = UiState()
        _profileReadme.value = UiState()
        profileReadmeLogin = null
        searchJob?.cancel()
        fetchedAt.clear()
        repoDetailCache.clear()
        detailKey = null
        branchesKey = null
        contributorsRepoKey = null
        startedRepos = false
        startedProfile = false
        startedIssues = false
        startedPulls = false
        startScheduler()
    }

    // ======================================================================
    // 页面刷新
    // ======================================================================

    private fun startScheduler() {
        // 旧的全局 60s 轮询已改为「仅当前页面每 60s 拉一次」：由各路由的 PollRefresh 驱动。
        scheduler.stop()
        scheduler.clear()
    }

    private fun stopScheduler() {
        scheduler.stop()
        scheduler.clear()
    }

    // ======================================================================
    // 缓存刷新策略（V3 澄清）
    //
    // 刷新缓存的触发条件（满足任意一条）：
    //  1. 用户手动刷新（下拉 / 重试按钮）—— 绕过缓存立即重拉；
    //  2. 打开页面时，同一内容距上次成功获取超过 60s —— 重拉；60s 内直接使用缓存，不发请求；
    //  3. 停留页面期间每 60s 拉一次「当前页面」的内容 —— 与现有数据对比，
    //     有差异才增量更新（插入新条目 / 更新变化条目），不显示 loading、不整页重绘。
    //
    // 实现：各 load 函数用 [fetchedAt] 记录同一内容 key 的上次成功获取时间；
    // 打开页面调用 load（force=false，命中 TTL 直接 return）；轮询 / 手动刷新调用 load（force=true）。
    // 页面级 60s 轮询由路由中的 PollRefresh 驱动（仅页面 RESUMED 时运行）。
    // ======================================================================

    /** 各内容最近一次成功获取的时间戳（毫秒）；key 由各 load 函数定义。 */
    private val fetchedAt = HashMap<String, Long>()

    /** 同一内容距上次成功获取是否仍在 60s 内。 */
    private fun isFresh(key: String): Boolean {
        val t = fetchedAt[key] ?: return false
        return System.currentTimeMillis() - t <= CACHE_TTL_MS
    }

    /** 记录一次成功获取。 */
    private fun markFetched(key: String) {
        fetchedAt[key] = System.currentTimeMillis()
    }

    /** 丢弃某 key 的新鲜度（写操作后调用，强制下次重新获取）。 */
    private fun invalidateFetched(key: String) {
        fetchedAt.remove(key)
    }

    /** 给定时间戳是否仍在 60s 内（用于磁盘缓存自带的时间戳）。 */
    private fun isFreshAt(timeMs: Long?): Boolean =
        timeMs != null && System.currentTimeMillis() - timeMs <= CACHE_TTL_MS

    /**
     * 增量合并列表：以新列表顺序为准，内容未变的条目复用旧实例（Compose 会跳过重组），
     * 新增条目插入、变化条目替换、消失条目移除。
     */
    private fun <T> mergeList(old: List<T>?, new: List<T>, key: (T) -> Any): List<T> {
        if (old == null) return new
        val oldByKey = old.associateBy(key)
        val result = ArrayList<T>(new.size + 2)
        for (item in new) {
            val prev = oldByKey[key(item)]
            result.add(if (prev == item) prev else item)
        }
        return result
    }

    /**
     * 成功拿到新数据后：内容相同 → 仅清掉 loading/refreshing（状态不变、不触发重组）；
     * 内容不同 → 替换并更新。
     */
    private fun <T> sameOrUpdate(state: UiState<T>, newData: T): UiState<T> =
        if (state.data == newData) {
            state.copy(loading = false, isRefreshing = false, error = null, noPermission = false)
        } else {
            state.withData(newData)
        }

    fun refreshAll() {
        // 当前页面各自通过 PollRefresh 刷新；保留空实现兼容旧调用。
    }

    // ======================================================================
    // 用户信息
    // ======================================================================

    private var startedProfile = false

    fun loadProfile(silent: Boolean = false, force: Boolean = false) {
        startedProfile = true
        val key = "profile"
        // 打开页面：60s 内已有数据直接用缓存，不发请求
        if (!force && _profile.value.data != null && isFresh(key)) return
        if (!silent) _profile.value = if (_profile.value.data == null) _profile.value.withLoading() else _profile.value.withRefreshing()
        viewModelScope.launch {
            val result = api.getUser()
            when (result) {
                is ApiResult.Success -> {
                    val account = store.activeAccount()
                    val ps = account?.let { probe.readEnvelope(it.id)?.permissionSet }
                    if (ps != null) _permissions.value = ps
                    markFetched(key)
                    _profile.value = sameOrUpdate(_profile.value, result.data.data)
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

    fun loadRepos(silent: Boolean = false, force: Boolean = false) {
        startedRepos = true
        val key = "repos"
        if (!force && _repos.value.data != null && isFresh(key)) return
        if (!silent) _repos.value = if (_repos.value.data == null) _repos.value.withLoading() else _repos.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.listMyRepos(page = 1, perPage = 100)) {
                is ApiResult.Success -> {
                    markFetched(key)
                    // 对比 + 增量合并：内容不变则不更新状态（不触发重组）
                    val merged = mergeList(_repos.value.data, result.data) { it.id }
                    _repos.value = sameOrUpdate(_repos.value, merged)
                }

                is ApiResult.NoPermission -> _repos.value = _repos.value.withNoPermission()
                else -> if (_repos.value.data == null) {
                    _repos.value = _repos.value.withError(result.userMessage())
                } else {
                    _repos.value = _repos.value.copy(isRefreshing = false)
                }
            }
        }
    }

    fun loadStarred(silent: Boolean = false, force: Boolean = false) {
        val key = "starred"
        if (!force && _starred.value.data != null && isFresh(key)) return
        if (!silent) _starred.value = if (_starred.value.data == null) _starred.value.withLoading() else _starred.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.listStarred(page = 1, perPage = 100)) {
                is ApiResult.Success -> {
                    markFetched(key)
                    val merged = mergeList(_starred.value.data, result.data) { it.id }
                    _starred.value = sameOrUpdate(_starred.value, merged)
                }

                is ApiResult.NoPermission -> _starred.value = _starred.value.withNoPermission()
                else -> if (_starred.value.data == null) {
                    _starred.value = _starred.value.withError(result.userMessage())
                } else {
                    _starred.value = _starred.value.copy(isRefreshing = false)
                }
            }
        }
    }

    /** 仓库详情页的仓库元信息（内存 TTL 缓存：打开页面 60s 内直接复用）。 */
    private val repoDetailCache = HashMap<String, Pair<Repo, Long>>()

    /**
     * 拉取单个仓库元信息（仓库详情页入口）。
     * 60s 内再次打开同一仓库直接返回缓存；[force] = true 时强制重新拉取（手动刷新 / 轮询）。
     * 失败返回 null（或过期缓存兜底），由调用方决定是显示错误还是回退。
     */
    suspend fun loadRepoDetail(owner: String, repo: String, force: Boolean = false): Repo? {
        val key = "repoDetail:$owner/$repo"
        val cached = repoDetailCache[key]
        if (!force && cached != null && isFreshAt(cached.second)) return cached.first
        return when (val result = api.getRepo(owner, repo)) {
            is ApiResult.Success -> {
                repoDetailCache[key] = result.data to System.currentTimeMillis()
                markFetched(key)
                result.data
            }

            else -> cached?.first
        }
    }

    fun loadBranches(owner: String, repo: String, force: Boolean = false) {
        val key = "branches:$owner/$repo"
        if (branchesKey != key) {
            branchesKey = key
            _branches.value = UiState()
        }
        // 打开页面：60s 内已有数据直接用缓存，不发请求
        if (!force && _branches.value.data != null && isFresh(key)) return
        _branches.value = if (_branches.value.data == null) _branches.value.withLoading() else _branches.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.listBranches(owner, repo)) {
                is ApiResult.Success -> {
                    markFetched(key)
                    _branches.value = sameOrUpdate(_branches.value, result.data.map { it.name })
                }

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

    private var branchesKey: String? = null

    private var contributorsRepoKey: String? = null

    /**
     * 拉取仓库全部贡献者（GET /repos/{owner}/{repo}/contributors，分页拉取直到不足一页）。
     *
     * GitHub 该接口最多返回约 500 位贡献者，因此按每页 100 最多翻 [CONTRIBUTORS_MAX_PAGES] 页；
     * 拉到的总数即「总共的贡献者人数」（主页「贡献者（N 人）」用它）。
     * 属于仓库主页的附加信息：失败不阻塞主页；切换仓库时清空上一个仓库的贡献者。
     */
    fun loadContributors(owner: String, repo: String, force: Boolean = false) {
        val key = "$owner/$repo"
        val ttlKey = "contributors:$key"
        if (contributorsRepoKey != key) {
            contributorsRepoKey = key
            _contributors.value = UiState()
        }
        // 打开页面：60s 内已有数据直接用缓存，不发请求
        if (!force && _contributors.value.data != null && isFresh(ttlKey)) return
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
                all.isNotEmpty() || lastResult is ApiResult.Success -> {
                    markFetched(ttlKey)
                    _contributors.value = sameOrUpdate(_contributors.value, all)
                }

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
    fun loadUserProfile(login: String, force: Boolean = false) {
        if (login.isBlank()) return
        val profileKey = "user:$login"
        val reposKey = "userRepos:$login"
        val sameLogin = userProfileLogin == login
        // 打开页面：60s 内已有同一用户的数据直接用缓存，不发请求
        if (!force && sameLogin && _userProfile.value.data != null && _userRepos.value.data != null &&
            isFresh(profileKey) && isFresh(reposKey)
        ) return
        if (!sameLogin) {
            userProfileLogin = login
            _userProfile.value = UiState()
            _userRepos.value = UiState()
        }
        _userProfile.value = if (_userProfile.value.data == null) _userProfile.value.withLoading() else _userProfile.value.withRefreshing()
        _userRepos.value = if (_userRepos.value.data == null) _userRepos.value.withLoading() else _userRepos.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.getUserByLogin(login)) {
                is ApiResult.Success -> {
                    markFetched(profileKey)
                    _userProfile.value = sameOrUpdate(_userProfile.value, result.data)
                    // 缓存该用户信息（贡献者详情页简介等），内容变化才更新
                    if (_userInfos.value[login] != result.data) _userInfos.value = _userInfos.value + (login to result.data)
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
                is ApiResult.Success -> {
                    markFetched(reposKey)
                    val merged = mergeList(_userRepos.value.data, result.data) { it.id }
                    _userRepos.value = sameOrUpdate(_userRepos.value, merged)
                }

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
    // V3：仓库操作 / 全局列表 / 个人资料
    // ======================================================================

    private var repoActionsKey: String? = null

    /** 拉取当前仓库的 Star / Watch 状态（仓库详情页进入时调用；60s 内不重复请求）。 */
    fun loadRepoActions(owner: String, repo: String, force: Boolean = false) {
        val key = "$owner/$repo"
        val ttlKey = "repoActions:$key"
        if (repoActionsKey != key) {
            repoActionsKey = key
            _repoStarred.value = null
            _repoWatching.value = null
        }
        if (!force && isFresh(ttlKey)) return
        viewModelScope.launch {
            val s = api.isRepoStarred(owner, repo)
            if (s != null && _repoStarred.value != s) _repoStarred.value = s
            val w = api.isRepoWatching(owner, repo)
            if (w != null && _repoWatching.value != w) _repoWatching.value = w
            if (s != null || w != null) markFetched(ttlKey)
        }
    }

    /** 切换 Star；[onDone] 参数为错误信息（null = 成功）。 */
    fun toggleStar(owner: String, repo: String, starred: Boolean, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            when (val result = api.starRepo(owner, repo, starred)) {
                is ApiResult.Success -> {
                    _repoStarred.value = starred
                    onDone(null)
                }

                else -> onDone(result.userMessage())
            }
        }
    }

    /** 切换 Watch；[onDone] 参数为错误信息（null = 成功）。 */
    fun toggleWatch(owner: String, repo: String, watching: Boolean, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            when (val result = api.watchRepo(owner, repo, watching)) {
                is ApiResult.Success -> {
                    _repoWatching.value = watching
                    onDone(null)
                }

                else -> onDone(result.userMessage())
            }
        }
    }

    /** Fork 仓库；[onDone] 返回 (fork 后的仓库, 错误信息)。 */
    fun forkRepo(owner: String, repo: String, onDone: (Repo?, String?) -> Unit) {
        viewModelScope.launch {
            when (val result = api.forkRepo(owner, repo)) {
                is ApiResult.Success -> onDone(result.data, null)
                else -> onDone(null, result.userMessage())
            }
        }
    }

    /** 修改仓库信息（重命名 / 描述 / 可见性 / 归档）；[onDone] 返回 (更新后的仓库, 错误信息)。 */
    fun updateRepo(
        owner: String,
        repo: String,
        name: String?,
        description: String?,
        private: Boolean?,
        archived: Boolean?,
        onDone: (Repo?, String?) -> Unit,
    ) {
        viewModelScope.launch {
            when (val result = api.updateRepo(owner, repo, name, description, private, archived)) {
                is ApiResult.Success -> {
                    val updated = result.data
                    val now = System.currentTimeMillis()
                    val newFull = "${updated.ownerLogin}/${updated.repoName}"
                    repoDetailCache["repoDetail:$owner/$repo"] = updated to now
                    if (newFull != "$owner/$repo") {
                        repoDetailCache["repoDetail:$newFull"] = updated to now
                        markFetched("repoDetail:$newFull")
                    }
                    markFetched("repoDetail:$owner/$repo")
                    // 仓库内容已变（重命名 / 可见性 / 归档）：让列表下次打开重新获取
                    invalidateFetched("repos")
                    invalidateFetched("starred")
                    onDone(updated, null)
                }

                else -> onDone(null, result.userMessage())
            }
        }
    }

    /** 删除仓库（危险操作）；[onDone] 参数为错误信息（null = 成功）。 */
    fun deleteRepo(owner: String, repo: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            when (val result = api.deleteRepo(owner, repo)) {
                is ApiResult.Success -> {
                    repoDetailCache.remove("repoDetail:$owner/$repo")
                    repoDetailCache.remove("repoDetail:${owner.lowercase()}/$repo")
                    invalidateFetched("repos")
                    invalidateFetched("starred")
                    onDone(null)
                }

                else -> onDone(result.userMessage())
            }
        }
    }

    /** 提交 Issue；[onDone] 返回 (新 Issue, 错误信息)。 */
    fun createIssue(owner: String, repo: String, title: String, body: String, onDone: (Issue?, String?) -> Unit) {
        viewModelScope.launch {
            when (val result = api.createIssue(owner, repo, title, body)) {
                is ApiResult.Success -> onDone(result.data, null)
                else -> onDone(null, result.userMessage())
            }
        }
    }

    /** 提交 PR；[onDone] 返回 (新 PR, 错误信息)。 */
    fun createPull(
        owner: String,
        repo: String,
        title: String,
        body: String,
        head: String,
        base: String,
        onDone: (PullRequest?, String?) -> Unit,
    ) {
        viewModelScope.launch {
            when (val result = api.createPull(owner, repo, title, body, head, base)) {
                is ApiResult.Success -> onDone(result.data, null)
                else -> onDone(null, result.userMessage())
            }
        }
    }

    /** 修改当前登录用户的个人资料；[onDone] 返回 (更新后的用户, 错误信息)。 */
    fun updateUser(
        name: String?,
        bio: String?,
        company: String?,
        location: String?,
        blog: String?,
        onDone: (UserInfo?, String?) -> Unit,
    ) {
        viewModelScope.launch {
            when (val result = api.updateUser(name, bio, company, location, blog)) {
                is ApiResult.Success -> {
                    _profile.value = _profile.value.withData(result.data)
                    onDone(result.data, null)
                }

                is ApiResult.NoPermission -> onDone(null, "当前 Token 缺少 user scope，无法修改个人资料")
                // GitHub 对缺少 user scope 的 OAuth Token 可能返回 403 或 404
                is ApiResult.HttpError -> if (result.code == 403 || result.code == 404) {
                    onDone(null, "修改资料需要 Token 具备 user scope（当前 Token 无此权限）")
                } else {
                    onDone(null, result.userMessage())
                }

                else -> onDone(null, result.userMessage())
            }
        }
    }

    /** 全局「议题」列表：involves:@me 的 open issue（60s TTL；force 用于手动刷新 / 轮询）。 */
    fun loadMyIssues(force: Boolean = false, silent: Boolean = false) {
        val key = "myIssues"
        if (!force && _myIssues.value.data != null && isFresh(key)) return
        if (!silent) _myIssues.value = if (_myIssues.value.data == null) _myIssues.value.withLoading() else _myIssues.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.searchIssues(MY_ISSUES_QUERY)) {
                is ApiResult.Success -> {
                    markFetched(key)
                    val merged = mergeList(_myIssues.value.data, result.data.items.filter { !it.isPullRequest }) { it.id }
                    _myIssues.value = sameOrUpdate(_myIssues.value, merged)
                }

                is ApiResult.NoPermission -> if (_myIssues.value.data == null) {
                    _myIssues.value = _myIssues.value.withNoPermission()
                } else {
                    _myIssues.value = _myIssues.value.copy(isRefreshing = false)
                }

                else -> if (_myIssues.value.data == null) {
                    _myIssues.value = _myIssues.value.withError(result.userMessage())
                } else {
                    _myIssues.value = _myIssues.value.copy(isRefreshing = false)
                }
            }
        }
    }

    /** 全局「拉取请求」列表：involves:@me 的 open PR（60s TTL；force 用于手动刷新 / 轮询）。 */
    fun loadMyPulls(force: Boolean = false, silent: Boolean = false) {
        val key = "myPulls"
        if (!force && _myPulls.value.data != null && isFresh(key)) return
        if (!silent) _myPulls.value = if (_myPulls.value.data == null) _myPulls.value.withLoading() else _myPulls.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.searchIssues(MY_PULLS_QUERY)) {
                is ApiResult.Success -> {
                    markFetched(key)
                    val merged = mergeList(_myPulls.value.data, result.data.items) { it.id }
                    _myPulls.value = sameOrUpdate(_myPulls.value, merged)
                }

                is ApiResult.NoPermission -> if (_myPulls.value.data == null) {
                    _myPulls.value = _myPulls.value.withNoPermission()
                } else {
                    _myPulls.value = _myPulls.value.copy(isRefreshing = false)
                }

                else -> if (_myPulls.value.data == null) {
                    _myPulls.value = _myPulls.value.withError(result.userMessage())
                } else {
                    _myPulls.value = _myPulls.value.copy(isRefreshing = false)
                }
            }
        }
    }

    private var profileReadmeLogin: String? = null

    /** 个人主页 README（`{login}/{login}` 仓库的 README.md）；没有 README 或 404 时置为空串。 */
    fun loadProfileReadme(login: String, force: Boolean = false, silent: Boolean = false) {
        if (login.isBlank()) return
        val key = "profileReadme:$login"
        val sameLogin = profileReadmeLogin == login
        if (!force && sameLogin && _profileReadme.value.data != null && isFresh(key)) return
        if (!sameLogin) {
            profileReadmeLogin = login
            _profileReadme.value = UiState()
        }
        if (!silent) _profileReadme.value = if (_profileReadme.value.data == null) _profileReadme.value.withLoading() else _profileReadme.value.withRefreshing()
        viewModelScope.launch {
            when (val result = api.getContents(login, login, "README.md", null)) {
                is ApiResult.Success -> {
                    val entry = result.data.firstOrNull()
                    val text = if (entry == null) "" else decodeContent(entry.content, entry.encoding) ?: ""
                    markFetched(key)
                    _profileReadme.value = sameOrUpdate(_profileReadme.value, text)
                }

                else -> {
                    val is404 = (result as? ApiResult.HttpError)?.code == 404
                    _profileReadme.value = if (is404) {
                        markFetched(key)
                        sameOrUpdate(_profileReadme.value, "")
                    } else if (_profileReadme.value.data == null) {
                        _profileReadme.value.withError(result.userMessage())
                    } else {
                        _profileReadme.value.copy(isRefreshing = false)
                    }
                }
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
        val key = "tree:$repoFullName@$branch"
        val cached = cache.getBranchIndex(repoFullName, branch)
        // 打开页面：磁盘缓存 60s 内直接用缓存，不发请求
        if (!force && cached != null && isFreshAt(cached.fetchedAtMs)) {
            markFetched(key)
            if (_fileTree.value.data != cached.payload.tree) {
                _fileTree.value = _fileTree.value.withData(cached.payload.tree, cached.fetchedAtMs, cached = true)
            }
            return
        }
        treeJob?.cancel()
        if (cached != null) {
            if (_fileTree.value.data != cached.payload.tree) {
                _fileTree.value = _fileTree.value.withData(cached.payload.tree, cached.fetchedAtMs, cached = true)
            }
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
                    markFetched(key)
                    // 对比 + 增量合并（按 path）
                    val merged = mergeList(_fileTree.value.data, tree.tree) { it.path }
                    _fileTree.value = sameOrUpdate(_fileTree.value, merged)
                }

                is ApiResult.NoPermission -> if (cached == null) _fileTree.value = _fileTree.value.withNoPermission()
                else -> if (cached == null) _fileTree.value = _fileTree.value.withError(result.userMessage())
            }
        }
    }

    /** 读取单个文件内容：缓存优先，miss 后走 Contents API，并落盘到 `code/{branch}/<path>`。 */
    fun loadCode(owner: String, repo: String, branch: String, repoFullName: String, path: String, force: Boolean = false) {
        val key = "code:$repoFullName@$branch:$path"
        val cachedText = cache.readCodeFile(repoFullName, branch, path)
        val cachedAt = cache.codeFileUpdatedAtMs(repoFullName, branch, path)
        // 打开页面：磁盘缓存 60s 内直接用缓存，不发请求
        if (!force && cachedText != null && isFreshAt(cachedAt)) {
            markFetched(key)
            if (_code.value.data != cachedText) _code.value = _code.value.withData(cachedText, cachedAt, cached = true)
            return
        }
        if (cachedText != null) {
            if (_code.value.data != cachedText) _code.value = _code.value.withData(cachedText, cachedAt, cached = true)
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
                    markFetched(key)
                    _code.value = sameOrUpdate(_code.value, decoded)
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
    fun loadReadme(owner: String, repo: String, branch: String, repoFullName: String, force: Boolean = false) {
        val key = "readme:$repoFullName@$branch"
        val cached = cache.readCodeFile(repoFullName, branch, "README.md")
        val cachedAt = cache.codeFileUpdatedAtMs(repoFullName, branch, "README.md")
        // 打开页面：磁盘缓存 60s 内直接用缓存，不发请求
        if (!force && cached != null && isFreshAt(cachedAt)) {
            markFetched(key)
            if (_readme.value.data != cached) _readme.value = _readme.value.withData(cached, cachedAt, cached = true)
            return
        }
        if (cached != null) {
            if (_readme.value.data != cached) _readme.value = _readme.value.withData(cached, cachedAt, cached = true)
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
                        markFetched(key)
                        return@launch
                    }
                    if (entry.size > 1024L * 1024L) {
                        if (cached == null) _readme.value = _readme.value.withData("")
                        markFetched(key)
                        return@launch
                    }
                    val decoded = decodeContent(entry.content, entry.encoding)
                    if (decoded == null) {
                        if (cached == null) _readme.value = _readme.value.withData("")
                        markFetched(key)
                        return@launch
                    }
                    cache.saveCodeText(repoFullName, branch, "README.md", decoded)
                    markFetched(key)
                    _readme.value = sameOrUpdate(_readme.value, decoded)
                }

                is ApiResult.NoPermission -> if (cached == null) _readme.value = _readme.value.withNoPermission()
                else -> if (cached == null) {
                    val is404 = (result as? ApiResult.HttpError)?.code == 404
                    if (is404) {
                        markFetched(key)
                        _readme.value = _readme.value.withData("")
                    } else {
                        _readme.value = _readme.value.withError(result.userMessage())
                    }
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
        val q = Triple(owner, repoFullName, state)
        val key = "issues:$repoFullName:$state"
        val sameQuery = currentIssueQuery == q
        // 打开页面：60s 内同一查询已有数据直接用缓存，不发请求
        if (!forceRefresh && sameQuery && _issues.value.data != null && isFresh(key)) return
        currentIssueQuery = q
        // 手动刷新（silent=false）才显示 loading / refreshing 指示；轮询 / 后台刷新不显示
        if (!silent) {
            _issues.value = _issues.value.withLoading()
        }
        viewModelScope.launch {
            when (val result = api.listIssues(owner, repo, state, 1, 100)) {
                is ApiResult.Success -> {
                    // Issue 列表接口会把 PR 也返回，这里按用户预期过滤掉 PR
                    val list = result.data.filter { !it.isPullRequest }
                    list.forEach { cache.putIssue(repoFullName, it) }
                    markFetched(key)
                    // 对比 + 增量合并（同查询时复用旧实例；切换 tab / 仓库时直接替换）
                    val merged = mergeList(if (sameQuery) _issues.value.data else null, list) { it.id }
                    _issues.value = sameOrUpdate(_issues.value, merged)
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
        val q = Triple(owner, repoFullName, state)
        val key = "pulls:$repoFullName:$state"
        val sameQuery = currentPullQuery == q
        // 打开页面：60s 内同一查询已有数据直接用缓存，不发请求
        if (!forceRefresh && sameQuery && _pullList.value.data != null && isFresh(key)) return
        currentPullQuery = q
        if (!silent) {
            _pullList.value = _pullList.value.withLoading()
        }
        viewModelScope.launch {
            when (val result = api.listPulls(owner, repo, state, 1, 100)) {
                is ApiResult.Success -> {
                    result.data.forEach { cache.putPull(repoFullName, it) }
                    markFetched(key)
                    val merged = mergeList(if (sameQuery) _pullList.value.data else null, result.data) { it.id }
                    _pullList.value = sameOrUpdate(_pullList.value, merged)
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

    private var detailKey: String? = null

    /**
     * Issue 详情：磁盘缓存可秒出预览；同一 Issue 60s 内再次打开直接用内存数据，不发请求；
     * 轮询（force=true）时拉取并与现有数据对比，有差异才更新（不显示 loading）。
     */
    fun loadIssueDetail(owner: String, repo: String, repoFullName: String, number: Int, force: Boolean = false) {
        val key = "detail:issue:$repoFullName#$number"
        val sameKey = detailKey == key
        // 打开页面：60s 内同一 Issue 已有完整数据（含评论）直接用缓存
        if (!force && sameKey && _detail.value.data != null && isFresh(key)) return
        detailKey = key
        if (!sameKey) _detail.value = UiState()
        val cached = cache.getIssue(repoFullName, number)
        if (_detail.value.data == null) {
            _detail.value = if (cached != null) {
                _detail.value.withData(DetailData(issue = cached.payload), cached.fetchedAtMs, cached = true)
            } else {
                _detail.value.withLoading()
            }
        }
        viewModelScope.launch {
            val issueResult = api.getIssue(owner, repo, number)
            val commentsResult = api.listIssueComments(owner, repo, number)
            when (issueResult) {
                is ApiResult.Success -> {
                    cache.putIssue(repoFullName, issueResult.data)
                    markFetched(key)
                    val newData = DetailData(
                        issue = issueResult.data,
                        comments = commentsResult.dataOrNull().orEmpty(),
                    )
                    _detail.value = sameOrUpdate(_detail.value, newData)
                }

                is ApiResult.NoPermission -> if (cached == null && _detail.value.data == null) _detail.value = _detail.value.withNoPermission()
                else -> if (cached == null && _detail.value.data == null) _detail.value = _detail.value.withError(issueResult.userMessage())
            }
        }
    }

    fun loadPullDetail(owner: String, repo: String, repoFullName: String, number: Int, force: Boolean = false) {
        val key = "detail:pull:$repoFullName#$number"
        val sameKey = detailKey == key
        // 打开页面：60s 内同一 PR 已有完整数据（含评论）直接用缓存
        if (!force && sameKey && _detail.value.data != null && isFresh(key)) return
        detailKey = key
        if (!sameKey) _detail.value = UiState()
        val cached = cache.getPull(repoFullName, number)
        if (_detail.value.data == null) {
            _detail.value = if (cached != null) {
                _detail.value.withData(DetailData(pull = cached.payload), cached.fetchedAtMs, cached = true)
            } else {
                _detail.value.withLoading()
            }
        }
        viewModelScope.launch {
            val prResult = api.getPull(owner, repo, number)
            val commentsResult = api.listPullComments(owner, repo, number)
            when (prResult) {
                is ApiResult.Success -> {
                    cache.putPull(repoFullName, prResult.data)
                    markFetched(key)
                    val newData = DetailData(
                        pull = prResult.data,
                        comments = commentsResult.dataOrNull().orEmpty(),
                    )
                    _detail.value = sameOrUpdate(_detail.value, newData)
                }

                is ApiResult.NoPermission -> if (cached == null && _detail.value.data == null) _detail.value = _detail.value.withNoPermission()
                else -> if (cached == null && _detail.value.data == null) _detail.value = _detail.value.withError(prResult.userMessage())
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

    fun loadNotifications(forceRefresh: Boolean = false, silent: Boolean = false) {
        val key = "notifications"
        // 打开页面：60s 内已有数据直接用缓存，不发请求
        if (!forceRefresh && _notifications.value.data != null && isFresh(key)) return
        if (!silent) {
            _notifications.value = if (_notifications.value.data == null) {
                _notifications.value.withLoading()
            } else {
                _notifications.value.withRefreshing()
            }
        }
        viewModelScope.launch {
            when (val result = api.listNotifications()) {
                is ApiResult.Success -> {
                    markFetched(key)
                    val merged = mergeList(_notifications.value.data, result.data) { it.id }
                    _notifications.value = sameOrUpdate(_notifications.value, merged)
                }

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

    private var searchJob: Job? = null

    /** 首页内嵌搜索：输入防抖 400ms 后自动搜索；清空时重置结果。 */
    fun setSearchQueryAuto(query: String) {
        _search.value = _search.value.copy(query = query)
        searchJob?.cancel()
        if (query.isBlank()) {
            _search.value = _search.value.copy(loading = false, error = null, noPermission = false, repos = null, issues = null, users = null)
            return
        }
        searchJob = viewModelScope.launch {
            delay(400)
            runSearch()
        }
    }

    /** 清空搜索状态。 */
    fun clearSearch() {
        searchJob?.cancel()
        _search.value = SearchState()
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

        /** 全局「议题」搜索条件：与当前用户相关（创建/指派/提及/评论）的 open issue。 */
        const val MY_ISSUES_QUERY = "is:issue is:open involves:@me"

        /** 全局「拉取请求」搜索条件：与当前用户相关的 open PR。 */
        const val MY_PULLS_QUERY = "is:pr is:open involves:@me"

        /** 缓存有效期：同一内容距上次获取不超过 60s 时，打开页面直接用缓存、不发请求。 */
        const val CACHE_TTL_MS = 60_000L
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
