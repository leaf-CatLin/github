# github

安卓版 GitHub 客户端（Kotlin + Jetpack Compose）

## 功能

| 模块 | 说明 |
| --- | --- |
| 登录 | GitHub Personal Access Token 登录，加密保存，支持多账号切换 |
| Code | 仓库列表 → 分支列表 → 文件树浏览 → 单文件查看 |
| Issue | 列表（open/closed 切换）+ 详情 + 评论 |
| Pull | 列表（open/closed 切换）+ 详情（含 +/− 行数、changed files） |
| 用户 | 个人信息页（头像 / 统计）、任意用户主页（资料 + 公开仓库）、权限清单、Token 类型与 ID |
| 搜索 | 仓库 / Issue / 用户 三类搜索（首页内嵌输入框直接搜索，V3） |
| Star | 我 Star 的仓库列表；Star / Watch / Fork 操作（V3） |
| 通知 | 通知（收件箱）列表 |
| Markdown | README / Markdown 文件渲染：标题、列表、表格、代码块、链接、图片（含 SVG）、HTML 标签 |
| 仓库操作 | 重命名 / 描述 / 可见性 / 归档 / 删除（仅 owner，V3） |
| Issue / PR | 列表 + 详情 + 评论 + Markdown；提交 Issue / 提交 PR（V3） |
| 导航 | 侧边抽屉 + 底部导航（仓库 / 议题 / PR / 收件箱 / 我的）；SVG 图标（V3） |
| 我的 | 资料、个人介绍 README、编辑资料、权限清单（V3） |

全部列表页支持下拉刷新。

## V3 更新

- **仓库操作**（`ui/repo/RepoSettingsScreen.kt`）：仓库主页右上角齿轮（仅仓库 owner 可见）进入「仓库设置」：
  - 重命名仓库、修改描述、切换可见性（公开 / 私有）、归档仓库（`PATCH /repos/{owner}/{repo}`）；
  - 危险操作：删除仓库（`DELETE`，二次确认、不可恢复）；删除 / 重命名后自动刷新仓库列表。
- **SVG 图标**（`ui/common/SvgIcon.kt` + `assets/icons/*.svg`）：引入 GitHub Octicons（MIT）SVG 图标集，由 Coil（coil-svg）解码并按主题色着色；底部导航、侧边抽屉、顶栏操作、仓库操作按钮均使用 SVG 图标。
- **Star / Watch / Fork 按钮**：任意仓库（含他人仓库）详情页信息卡下方提供 Star / Watch（可切换已 Star / 已 Watch）与 Fork 按钮；状态来自 `GET /user/starred/...`、`GET /repos/.../subscription`；成功 / 失败有 Toast 提示，计数即时更新。
- **提交 Issue**：Issue 列表右上角「+」→ 填写标题与 Markdown 描述 → 提交（`POST /repos/{owner}/{repo}/issues`）；成功后进入新 Issue 详情并刷新列表。
- **提交 Pull Request**：PR 列表右上角「+」→ 指定目标仓库（owner/repo）、base 分支、来源用户（fork owner）与 head 分支（`POST /repos/{owner}/{repo}/pulls`）；跨仓库 PR 自动使用 `owner:branch` 形式的 head；预填当前仓库、默认分支与当前用户。
- **侧边抽屉 + 底部导航**（`ui/nav/AppShell.kt`）：
  - 菜单改为侧边弹出栏（参考 GitHub 网站风格）：用户资料头部 + 「我的仓库列表 / 议题 Issue / 拉取请求 PR / 收件箱 / 我 Star 的仓库 / 我的 / 设置 / 账号管理」；不再跳「账号管理」页面；
  - 底部导航栏（现代应用经典样式）：「仓库 / 议题 / PR / 收件箱 / 我的」；「我的」显示当前用户头像、不展示文字；
  - 新增全局「议题」「拉取请求」页（`involves:@me` 的 open 项），点击进入对应 Issue / PR 详情。
- **首页内嵌搜索**：首页（我的仓库）顶部直接放搜索输入框（输入防抖自动搜索：仓库 / 用户 / Issue 三类），结果直接展示在首页，不再跳独立搜索页；用户结果可点击进入用户主页。
- **「我的」页**（`ui/profile/`）：
  - 展示个人介绍 README（`{login}/{login}` 仓库的 README.md，Markdown 渲染 + 图片 / SVG）；
  - 「编辑资料」（铅笔图标）：可修改昵称 / 简介 / 公司 / 所在地 / 博客（`PATCH /user`，需要 Token 具备 `user` scope，无权限时给出提示）。
- **缓存刷新策略（重新澄清）**：
  - 打开页面时，同一内容距上次成功获取 **≤ 60s** 直接用缓存（不发请求），**> 60s** 才重新拉取；
  - 停留页面期间每 **60s** 拉一次**当前页面**内容，与现有数据对比，有差异才增量更新（新条目插入 / 变化条目更新 / 不显示 loading、不整页重绘）；离开页面或切后台即暂停；
  - 用户手动刷新（下拉 / 重试）始终立即强制重拉；
  - 写操作（Star / Watch / Fork、改名、删除、新建 Issue / PR、改资料）成功后刷新相关数据。
- 版本：`3.0.0`（versionCode 4）。

## V2.1 更新

- **SVG 支持**：接入 `coil-svg`（`coil.decode.SvgDecoder`），README 里的 `<img src="*.svg">`、徽章、贡献图等 SVG 图片可直接渲染；SVG 解析失败或地址无法访问时仍回退为 alt 文本。
- **Markdown 渲染细节**：
  - 图片**保持原始大小**：图片像素按 dp（GitHub CSS px）语义处理，小徽章不会再被拉满整行；只有原始宽度超过可用宽度时才等比缩小到屏幕宽度；
  - 行内 HTML 标签（`<sub>` `<sup>` `<span>` 等）内的 Markdown 正常解析（与 GitHub 一致），块级 HTML（`<div>` `<p>` `<table>` 等）内按原始 HTML 处理；
  - 支持 `<a><picture><img ...></picture></a>` 等「链接包图片」的嵌套图片渲染（徽章、hero 图等）；
  - **Issue / PR 详情页**的正文与评论改为 Markdown 渲染（标题、列表、代码块、表格、链接、图片、HTML；相对图片按仓库默认分支解析）。
- **图片 / 头像缓存**：`GitHubApp` 提供全局 Coil `ImageLoader`（实现 `ImageLoaderFactory`）：
  - 内存缓存：最多 25% 可用内存；
  - 磁盘缓存：`cacheDir/image_cache`，上限 100MB，跨重启保留；同一头像/图片 URL 不再重复下载（GitHub 头像 URL 自带长缓存头，命中即不请求）。
  - 头像加载中 / 加载失败时显示首字母圆形占位（网络慢或头像失效不再空白）。
- **用户主页**（`ui/user/UserProfileScreen.kt`）：
  - 新增 `user/{login}` 路由：头像、昵称、简介、公司 / 所在地 / 博客 / 邮箱、统计、注册时间、公开仓库列表（点击进入仓库），并可在浏览器打开 GitHub 主页。
  - 仓库主页信息卡新增**作者入口**（头像 + 名称 + 「查看作者主页」）；贡献者头像、贡献者详情行也可点击进入对应用户主页。
  - 「我的」页新增当前登录用户的头像展示。
- **贡献者**（`ui/repo/RepoDetailScreen.kt` + `ui/contributors/ContributorsScreen.kt`）：
  - 仓库主页标题改为「贡献者（N 人）」，N = **总共贡献者人数**；头像最多展示**前 7 位**（分页拉取，`CONTRIBUTORS_MAX_PAGES=5 × 100`，约覆盖 GitHub 该接口上限 500 位）。
  - 点击贡献者卡片进入**贡献者详情页**：每个用户一行（头像 + 昵称 + 简介），简介按行通过 `GET /users/{login}` 按需加载并缓存，点击行进入用户主页。
- 版本：`2.1.0`（versionCode 3）。

## V2 更新

- **Markdown 渲染增强**（`ui/markdown/`）：
  - 支持 GitHub 风格 HTML 标签：`<a>`、`<img>`、`<div>`、`<p>`、`<span>`、`<br>` 等，嵌套 HTML 递归处理；标签剥离、内容按原始 HTML 语义渲染（块级 HTML 内不再二次解析 Markdown；行内标签的 Markdown 解析见 V2.1）。
  - 支持 `![alt](src)` 图片语法与 `[![alt](img)](url)` 徽章图片（点击打开链接）。
  - 图片地址解析：相对路径按当前文件所在目录解析并拼到 `raw.githubusercontent.com`（支持 `./`、`../`、`/` 仓库根路径、绝对 URL）；加载失败或无法解析时回退为 alt 文本。
  - http(s) 链接可点击打开浏览器。
- **仓库主页**（`ui/repo/RepoDetailScreen.kt`）：
  - 顶部展示仓库基本信息：描述、语言、默认分支、Star / Fork / Issue / 大小。
  - 新增「贡献者」区块：头像、昵称、贡献数（`GET /repos/{owner}/{repo}/contributors`，前 100）。
  - Fork 仓库展示「Fork 自 {源仓库}」并可点击进入源仓库。
  - 「功能」入口（代码 / 分支 / Issue / PR）移动到 README 上方。
- **代码查看**（`ui/code/CodeViewerScreen.kt`）：
  - 取消逐行左右滚动，改为整页左右滚动（超出屏幕时整体横向滚动）。
  - 设置页新增「代码查看 → 自动换行」开关：默认关闭（不换行、左右滚动），开启后长行自动换行；偏好持久化保存。
- **解析器修复**：带语言名的围栏代码块识别、表格行解析、嵌套链接解析、未闭合 `**` 按字面渲染。

## 三项核心需求的实现

### ① 自动探索 Token 权限（无权限隐藏 + 点击弹「无权限」）

权限模型见 `data/auth/Permission.kt`，探测见 `data/auth/ScopeProbe.kt`。

- **classic PAT**：读 `X-OAuth-Scopes` 响应头，按 scope 直接映射权限（映射表见 `ScopeProbe.kt` 注释）。
- **fine-grained PAT**：GitHub 不返回 scope 头，改用能力探针 `GitHubApi.probePermission()` 逐项探测（2xx = 有权限，403/404 = 无权限）。
- **写权限不可安全探测**（探针会污染真实数据），因此 `ISSUE_WRITE` / `PR_WRITE` 探针返回 `null`，按保守策略视为无权限。
- 只要有一个探针拿到确定答案就置 `resolved = true`；网络失败时保持 `resolved = false`，**功能不会被误隐藏**。
- UI 层：`PermissionSet.isDenied(p)` 为真时该入口**直接不渲染**（`RepoDetailScreen`）；若仍被触达（例如深链），调用 `onDenied(p)` → 根节点统一弹出标题为「无权限」的 `AlertDialog`。

### ② 加密保存 Token（可多个切换登录）

见 `data/auth/TokenStoreImpl.kt` + `data/auth/TokenCipher.kt`。

- 主密钥由 Android Keystore 托管（`MasterKey`，AES256_GCM），落盘为整文件密文信封：
  ```json
  { "v": 1, "alg": "AES-256-GCM", "iv": "<base64>", "ct": "<base64>" }
  ```
  `token.json` 中**不含任何明文 Token**。
- 支持多账号：新增 / 切换 / 重命名 / 删除 / 退出登录；`Token_ID` = `SHA-256(明文 token)` 前 12 位十六进制，用作目录名与账号标识。
- `token.json` 被外部删除或损坏时，会从内存快照兜底恢复并重写文件。

### ③ 自动缓存（V3 澄清后的刷新策略）

见 `data/cache/`、`ui/AppViewModel.kt` 与 `ui/common/PollRefresh.kt`。

- **刷新缓存的触发条件（满足任意一条）**：
  1. 用户手动刷新（下拉 / 重试按钮）—— 绕过缓存立即重拉；
  2. 打开页面时，同一内容距上次成功获取 **超过 60s** —— 重拉；**60s 内直接用缓存、不发请求**；
  3. 停留页面期间每 **60s** 拉一次**当前页面**的内容 —— 与现有数据对比，有差异才增量更新（新条目插入 / 变化条目更新），不显示 loading、不整页重绘；离开页面 / 切后台自动暂停。
- 实现：`AppViewModel` 用 `fetchedAt` 记录各内容上次成功获取时间（key 由各 load 函数定义）实现 60s TTL；
  各路由的 `PollRefresh` 驱动「当前页面」的 60s 轮询（仅 RESUMED 时计时）；
  列表更新走 `mergeList` + `sameOrUpdate`：内容不变不发射、不重组；变化时按 key 增量合并。
- **读取侧缓存**：`RepoCache` 磁盘文件（代码 / 分支索引 / Issue / PR）只要存在就可先展示；是否发起刷新由上面的 60s TTL 决定。
- 写操作（Star / Watch / Fork、仓库改名 / 删除、新建 Issue / PR、编辑资料）成功后会使相关缓存失效 / 立即刷新。
- `CacheEntry.isStale()` 仅用于 UI 展示「上次更新时间」，不影响可读性。
- 二进制文件与 >1MB 的文件不落盘（页面上提示「二进制文件，不预览」）。

## 缓存目录规格

缓存根目录 = `context.filesDir`（设置页可查看真实路径）。

```
├─login
│      token.json                       # AES-256-GCM 密文信封，无明文 token
└─tmp
    ├─private                           # 按 Token 隔离
    │  └─{Token_ID}
    │      └─writer
    │          └─{repo_name}
    │              ├─code
    │              │  └─{分支名}
    │              │          <仓库代码，按仓库相对路径直接铺开>
    │              ├─Issue
    │              │      {Issue号}.json
    │              └─pull
    │                      {Pr号}.json
    ├─rope                              # 跨 Token 共享
    │  └─writer
    │      └─{repo_name}
    │          ├─code
    │          │  └─{分支名}
    │          │          <仓库代码>
    │          ├─Issue
    │          │      {Issue号}.json
    │          └─pull
    │                  {Pr号}.json
    └─user
        └─{Token_ID}
                INFO.json               # 用户信息 + 权限
```

几点约定：

- `writer` 与 `repo_name` 是规格中的固定层级名，`repo_name` 由 `owner/name` 折叠为单层 `owner_name`（`/` 不能做目录名）。
- **`code/{分支名}/` 下直接就是仓库代码内容**，不额外套一层 `code` 目录。规格里的 `code` 只是「代码内容」的语义标记，不是文件名也不是文件夹名。
- 分支名中的 `/` 会被净化为 `_`（如 `feature/login` → `feature_login`），保证单层目录。
- 写入时 `private` 与 `rope` 双写，读取时优先 `private`，miss 后回退 `rope`。
- 所有落盘均为**原子写**（先写 `*.tmp`，fsync 后 rename），避免半成品文件。

## 构建

需要 JDK 17、Android SDK（compileSdk 36）。

```bash
./gradlew :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> Windows 下若多人/多进程并发构建，请使用 `scripts/gradle.ps1` 串行化，避免 Kotlin 增量缓存被并发写坏：
> ```powershell
> .\scripts\gradle.ps1 --no-daemon :app:assembleDebug
> ```

## 测试

```bash
./gradlew :app:testDebugUnitTest
```

单元测试覆盖：缓存路径规格与 TTL 语义、Token 加密往返与多账号、GitHub API 状态码映射（MockWebServer）、Markdown 解析器（图片 / HTML 标签 / 表格 / 列表 / 链接等）。

## 技术栈

Kotlin 2.2 · Jetpack Compose (Material3) · Navigation Compose · OkHttp 5 · kotlinx.serialization · AndroidX Security Crypto · Coil 2（图片加载 + SVG） · Robolectric

## License

MIT
