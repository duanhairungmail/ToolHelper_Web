param([switch]$Offline)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
# 仅构建项目下独立组件，不修改系统Node/npm，不读取旧ToolHelper包。
$taskProject = Split-Path -Parent $PSScriptRoot
$taskRuntime = Join-Path $taskProject '.runtime'
$taskVersion = '22.23.5'
$taskSha = '4a191082e9706866830379d577d2cc8a50c776fcd9436a8d061b063ed0d9a0e3'
if (-not [Environment]::Is64BitOperatingSystem -or $env:OS -ne 'Windows_NT') { throw '首版独立组件仅支持Windows x64' }
$taskTools = Join-Path $taskRuntime 'nodered-tools'
$taskNodeRoot = Join-Path $taskTools "node-v$taskVersion-win-x64"
$taskNodeZip = "$taskNodeRoot.zip"
New-Item -ItemType Directory -Force -Path $taskTools | Out-Null
if (-not (Test-Path -LiteralPath $taskNodeZip)) {
    if ($Offline) { throw '离线缓存缺少官方Node ZIP' }
    Invoke-WebRequest -Uri "https://nodejs.org/dist/v$taskVersion/node-v$taskVersion-win-x64.zip" -OutFile "$taskNodeZip.partial"
    Move-Item -LiteralPath "$taskNodeZip.partial" -Destination $taskNodeZip
}
if ((Get-FileHash -LiteralPath $taskNodeZip -Algorithm SHA256).Hash.ToLowerInvariant() -ne $taskSha) { throw 'Node ZIP官方SHA256校验失败' }
if (-not (Test-Path -LiteralPath "$taskNodeRoot/node.exe")) { Expand-Archive -LiteralPath $taskNodeZip -DestinationPath $taskTools }
$taskNode = Join-Path $taskNodeRoot 'node.exe'
$taskNpm = Join-Path $taskNodeRoot 'node_modules/npm/bin/npm-cli.js'
$taskBuild = Join-Path $taskRuntime ('nodered-builds/' + [guid]::NewGuid().ToString())
$taskHost = Join-Path $taskBuild 'app/host'
$taskTargetNode = Join-Path $taskBuild 'app/node'
New-Item -ItemType Directory -Force -Path $taskHost, $taskTargetNode | Out-Null
foreach ($taskFile in @('package.json', 'package-lock.json', 'server.cjs', 'security.cjs', 'public')) {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $taskFile) -Destination $taskHost -Recurse
}
Copy-Item -LiteralPath "$taskNodeRoot/node.exe", "$taskNodeRoot/LICENSE" -Destination $taskTargetNode
Push-Location $taskHost
try {
    $taskArgs = @($taskNpm, 'ci', '--ignore-scripts', '--cache', (Join-Path $taskRuntime 'npm-cache'), '--registry', 'https://registry.npmjs.org', '--no-audit', '--no-fund')
    if ($Offline) { $taskArgs += '--offline' }
    & $taskNode @taskArgs
    if ($LASTEXITCODE -ne 0) { throw '独立npm ci失败' }
    # 串口包携带预构建N-API绑定；实际加载失败直接终止，不对未知包运行安装脚本。
    & $taskNode -e "require('@serialport/bindings-cpp').autoDetect();require('@openp4nr/modbus-serial');console.log('NATIVE_BINDINGS_OK')"
    if ($LASTEXITCODE -ne 0) { throw '串口原生绑定或Modbus依赖加载失败' }
} finally { Pop-Location }
$taskLock = Get-Content -LiteralPath "$taskHost/package-lock.json" -Raw | ConvertFrom-Json -AsHashtable
$taskLicenses = foreach ($taskEntry in $taskLock.packages.GetEnumerator() | Sort-Object Key) {
    if ($taskEntry.Key -eq '') { continue }
    $taskPackagePath = Join-Path $taskHost $taskEntry.Key
    if (Test-Path -LiteralPath "$taskPackagePath/package.json") {
        $taskPackageInfo = Get-Content -LiteralPath "$taskPackagePath/package.json" -Raw | ConvertFrom-Json
        [pscustomobject]@{ name = $taskPackageInfo.name; version = $taskPackageInfo.version; license = $taskEntry.Value['license']; source = $taskEntry.Value['resolved']; integrity = $taskEntry.Value['integrity'] }
    }
}
@{ node = @{ version = $taskVersion; sha256 = $taskSha; source = "https://nodejs.org/dist/v$taskVersion/" }; packages = @($taskLicenses) } |
    ConvertTo-Json -Depth 8 | Set-Content -LiteralPath "$taskBuild/COMPONENTS.json" -Encoding utf8
Copy-Item -LiteralPath "$PSScriptRoot/THIRD-PARTY-NOTICES.md" -Destination $taskBuild
# 保留各包原LICENSE/NOTICE，不裁剪node_modules；全量枚举包括点文件。
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$taskFiles = @(Get-ChildItem -LiteralPath $taskBuild -Recurse -Force -File | Sort-Object FullName)
if ($taskFiles.Count -gt 30000) { throw '组件条目数超过解压配额' }
$taskHashInput = foreach ($taskFile in $taskFiles) {
    $taskRelative = $taskFile.FullName.Substring($taskBuild.Length + 1).Replace('\', '/')
    if ($taskRelative.Length -gt 220 -or ($taskRelative.Split('/').Count -gt 24) -or ($taskFile.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw "不支持的组件路径：$taskRelative" }
    "$taskRelative $((Get-FileHash -LiteralPath $taskFile.FullName -Algorithm SHA256).Hash)"
}
$taskDigest = [Security.Cryptography.SHA256]::Create()
try { $taskBuildId = ([BitConverter]::ToString($taskDigest.ComputeHash([Text.Encoding]::UTF8.GetBytes(($taskHashInput -join "`n"))))).Replace('-', '').ToLowerInvariant().Substring(0, 24) }
finally { $taskDigest.Dispose() }
$taskArtifacts = Join-Path $taskRuntime 'nodered-artifacts'
New-Item -ItemType Directory -Force -Path $taskArtifacts | Out-Null
$taskName = "toolhelper-nodered-$taskBuildId-win-x64.zip"
$taskZipPath = Join-Path $taskArtifacts $taskName
if (-not (Test-Path -LiteralPath $taskZipPath)) {
    $taskStream = [IO.File]::Open("$taskZipPath.partial", [IO.FileMode]::CreateNew)
    $taskZip = [IO.Compression.ZipArchive]::new($taskStream, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($taskFile in $taskFiles) {
            $taskRelative = $taskFile.FullName.Substring($taskBuild.Length + 1).Replace('\', '/')
            $taskZipEntry = $taskZip.CreateEntry($taskRelative, [IO.Compression.CompressionLevel]::Optimal)
            $taskZipEntry.LastWriteTime = [DateTimeOffset]::new(2026, 1, 1, 0, 0, 0, [TimeSpan]::Zero)
            $taskInput = [IO.File]::OpenRead($taskFile.FullName)
            $taskOutput = $taskZipEntry.Open()
            try { $taskInput.CopyTo($taskOutput) } finally { $taskOutput.Dispose(); $taskInput.Dispose() }
        }
    } finally { $taskZip.Dispose(); $taskStream.Dispose() }
    Move-Item -LiteralPath "$taskZipPath.partial" -Destination $taskZipPath
}
$taskRelease = @{ schemaVersion = 1; buildId = $taskBuildId; platform = 'win-x64'; nodeVersion = $taskVersion; nodeRedVersion = '5.0.10'; fileName = $taskName; size = (Get-Item -LiteralPath $taskZipPath).Length; sha256 = (Get-FileHash -LiteralPath $taskZipPath -Algorithm SHA256).Hash.ToLowerInvariant() }
$taskRelease | ConvertTo-Json | Set-Content -LiteralPath "$taskArtifacts/release.json.tmp" -Encoding utf8
Move-Item -LiteralPath "$taskArtifacts/release.json.tmp" -Destination "$taskArtifacts/release.json" -Force
Write-Output "BUILD_OK buildId=$taskBuildId files=$($taskFiles.Count) directory=$taskBuild"
