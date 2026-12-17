# 串行化 Gradle 构建的包装脚本
#
# 背景：多个 agent 共用同一个 app/build 目录，并发跑 Gradle 会互相破坏
# Kotlin 增量缓存（Could not delete kotlin-classes / PersistentMapImpl 异常）。
# 因此所有构建都必须经由本脚本获取文件锁后串行执行。
#
# 用法：
#   .\scripts\gradle.ps1 :app:compileDebugKotlin
#   .\scripts\gradle.ps1 :app:testDebugUnitTest --tests "com.github.catlina.data.api.*"
#   .\scripts\gradle.ps1 --status          # 查看锁状态
#
# 锁实现：用独占创建的目录 `.build-lock`（New-Item -ItemType Directory 在已存在时会失败，
# 这是一个原子的「创建即加锁」语义）。进程崩溃留下的僵死锁超过 20 分钟会被强制回收。

param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$lockDir = Join-Path $root '.build-lock'
$lockInfo = Join-Path $lockDir 'owner.txt'
$staleMinutes = 20
$waitTimeoutSec = 1800

if ($GradleArgs.Count -eq 1 -and $GradleArgs[0] -eq '--status') {
    if (Test-Path $lockDir) {
        Write-Host "LOCKED by:"
        if (Test-Path $lockInfo) { Get-Content $lockInfo } else { Write-Host "  (no owner info)" }
        $age = (Get-Date) - (Get-Item $lockDir).CreationTime
        Write-Host ("age: {0:mm\:ss}" -f $age)
    } else {
        Write-Host "FREE"
    }
    exit 0
}

$owner = "$env:USERNAME|$($MyInvocation.InvocationName)|pid=$PID|$(Get-Date -Format o)"
$deadline = (Get-Date).AddSeconds($waitTimeoutSec)
$acquired = $false

while ((Get-Date) -lt $deadline) {
    try {
        New-Item -ItemType Directory -Path $lockDir -ErrorAction Stop | Out-Null
        Set-Content -Path $lockInfo -Value $owner -Encoding utf8
        $acquired = $true
        break
    } catch {
        # 锁已被占用：检查是否为僵死锁
        if (Test-Path $lockDir) {
            $age = (Get-Date) - (Get-Item $lockDir).CreationTime
            if ($age.TotalMinutes -gt $staleMinutes) {
                Write-Host ("[gradle.ps1] 回收僵死锁（已 {0:mm\:ss}）" -f $age)
                Remove-Item -Recurse -Force $lockDir -ErrorAction SilentlyContinue
                continue
            }
        }
        Start-Sleep -Milliseconds 1500
    }
}

if (-not $acquired) {
    Write-Host "[gradle.ps1] 等待构建锁超时（$waitTimeoutSec 秒）" -ForegroundColor Red
    exit 1
}

# 把参数安全地拼成 cmd 命令行：含空白的参数用双引号包住，内部引号加倍。
function ConvertTo-CmdArg([string]$a) {
    if ($a -match '[\s"&|<>^]') {
        return '"' + ($a -replace '"', '""') + '"'
    }
    return $a
}

try {
    Write-Host "[gradle.ps1] 获得构建锁，开始执行: $($GradleArgs -join ' ')"
    $start = Get-Date
    Push-Location $root
    # 关键：gradlew 必定把 Gradle 警告写到 stderr
    #（例如 "Warning: SDK processing. This version only understands SDK XML versions up to 3..."），
    # PS 5.1 会把原生命令的 stderr 提升为 NativeCommandError；只要 ErrorActionPreference
    # 是 Stop（或调用方把它设回 Stop）就会中断脚本，并且丢失真实退出码。
    # 解决：把调用写进临时 .bat，用 `call gradlew.bat ... 2>&1` 让 stderr 在 cmd 内部
    # 合并进 stdout —— PowerShell 完全看不到独立的 stderr 流，既保留实时输出，也保留准确退出码。
    # 临时 .bat 放在锁目录里，finally 删锁时一并清理；这也避免了多层嵌套引号被 cmd 误解析。
    $savedEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $tmpBat = Join-Path $lockDir 'run.bat'
    try {
        $argLine = ($GradleArgs | ForEach-Object { ConvertTo-CmdArg $_ }) -join ' '
        $batLines = @(
            '@echo off',
            "cd /d `"$root`"",
            ('call gradlew.bat ' + $argLine + ' 2>&1'),
            'exit /b %ERRORLEVEL%'
        )
        Set-Content -Path $tmpBat -Value $batLines -Encoding Default
        & cmd.exe /d /c $tmpBat
        $code = $LASTEXITCODE
    } finally {
        Remove-Item -Force $tmpBat -ErrorAction SilentlyContinue
        $ErrorActionPreference = $savedEap
        Pop-Location
    }
    $elapsed = (Get-Date) - $start
    Write-Host ("[gradle.ps1] 结束，exit=$code，耗时 {0:mm\:ss}" -f $elapsed)
    exit $code
} finally {
    Remove-Item -Recurse -Force $lockDir -ErrorAction SilentlyContinue
}
