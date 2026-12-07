$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$versionPath = Join-Path $repo 'VERSION'
$releaseRoot = Join-Path $repo 'release'
$buildScript = Join-Path $PSScriptRoot 'release.ps1'

function Get-WorktreeStatus {
    $status = @(git -C $repo status --short --untracked-files=all)
    if ($LASTEXITCODE -ne 0) { throw '无法读取 Git 工作树状态。' }
    return $status
}

$currentVersion = (Get-Content -LiteralPath $versionPath -Raw).Trim()
Write-Host "ToolHelper_Web 本地打包（当前 VERSION：$currentVersion）"
Write-Host '1. 正式打包（更新 VERSION，手动提交后继续）'
Write-Host '2. 本地试打包（不修改 VERSION，不提交）'
Write-Host '0. 退出'
$mode = (Read-Host '请选择').Trim()
if ($mode -in @('', '0')) { exit 2 }
if ($mode -notin @('1', '2')) { throw '无效选项，请选择 1、2 或 0。' }

if ($mode -eq '1') {
    $version = (Read-Host "输入发布版本（例如 1.0.1；回车沿用 $currentVersion）").Trim()
    if (-not $version) { $version = $currentVersion }
} else {
    $version = (Read-Host '输入本地候选版本（例如 1.0.1-rc.1；回车取消）').Trim()
    if (-not $version) { exit 2 }
}
if ($version -notmatch '\A(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?\z') {
    throw '版本格式错误，请输入不带 v 的版本号，例如 1.0.1 或 1.0.1-rc.1。'
}
# 提前检查同版本产物，避免改完 VERSION 或手动提交后才遇到冲突。
$baseName = "ToolHelper_Web_v$version"
foreach ($suffix in @('.zip', '.zip.sha256', '-manifest.json')) {
    if (Test-Path -LiteralPath (Join-Path $releaseRoot "$baseName$suffix")) {
        throw "版本 $version 的产物已存在。请先归档同版本产物或改用其他版本；本次不会覆盖。"
    }
}

if ($mode -eq '1') {
    $status = @(Get-WorktreeStatus)
    if ($version -cne $currentVersion) {
        Set-Content -LiteralPath $versionPath -Value $version -Encoding ascii
        Write-Host "已将 VERSION 更新为 $version。"
        $status = @(Get-WorktreeStatus)
    }
    while ($status.Count -gt 0) {
        Write-Host '以下是当前未提交的改动。请在另一个终端或 Git 客户端检查并手动提交；本脚本不提交或推送。'
        $status | ForEach-Object { Write-Host $_ }
        $action = (Read-Host '提交后按回车复查，输入 Q 退出（保留已写入的 VERSION）').Trim()
        if ($action -eq 'Q') { exit 2 }
        $status = @(Get-WorktreeStatus)
    }
    # 工作树干净还不够：确认等待期间没有把另一个版本提交进去。
    $committedVersion = @(git -C $repo show 'HEAD:VERSION')
    if ($LASTEXITCODE -ne 0 -or ($committedVersion -join "`n").Trim() -cne $version -or
        (Get-Content -LiteralPath $versionPath -Raw).Trim() -cne $version) {
        throw "当前 VERSION 或 HEAD 中提交的 VERSION 不是 $version，停止正式打包。"
    }
    $buildArgs = @('-Version', $version)
} else {
    $buildArgs = @('-Version', $version, '-AllowDirty')
}

& (Join-Path $PSHOME 'pwsh.exe') -NoProfile -File $buildScript @buildArgs
if ($LASTEXITCODE -ne 0) { throw "打包失败（退出码 $LASTEXITCODE）。请查看上方错误。" }
