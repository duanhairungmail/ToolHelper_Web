param(
    [Parameter(Mandatory = $true)][string]$NodeRedVersion,
    [Parameter(Mandatory = $true)][string]$DestinationZip,
    [Parameter(Mandatory = $true)][string]$CacheRoot
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$nodeVersion = '22.23.5'
$nodeSha256 = '4a191082e9706866830379d577d2cc8a50c776fcd9436a8d061b063ed0d9a0e3'
if ($NodeRedVersion -notmatch '^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$') { throw '拒绝非正式 Node-RED 版本' }
if ($env:OS -ne 'Windows_NT' -or -not [Environment]::Is64BitOperatingSystem) { throw '仅支持 Windows x64' }
$cache = [IO.Path]::GetFullPath($CacheRoot)
$destination = [IO.Path]::GetFullPath($DestinationZip)
New-Item -ItemType Directory -Force -Path $cache, (Split-Path -Parent $destination) | Out-Null
$nodeZip = Join-Path $cache "node-v$nodeVersion-win-x64.zip"
$nodeUrl = "https://nodejs.org/dist/v$nodeVersion/node-v$nodeVersion-win-x64.zip"
if (-not (Test-Path -LiteralPath $nodeZip -PathType Leaf) -or (Get-FileHash -LiteralPath $nodeZip -Algorithm SHA256).Hash.ToLowerInvariant() -ne $nodeSha256) {
    Remove-Item -LiteralPath $nodeZip -Force -ErrorAction SilentlyContinue
    Invoke-WebRequest -Uri $nodeUrl -OutFile "$nodeZip.partial"
    if ((Get-FileHash -LiteralPath "$nodeZip.partial" -Algorithm SHA256).Hash.ToLowerInvariant() -ne $nodeSha256) {
        Remove-Item -LiteralPath "$nodeZip.partial" -Force -ErrorAction SilentlyContinue
        throw 'Node.js 官方运行时 SHA-256 校验失败'
    }
    Move-Item -LiteralPath "$nodeZip.partial" -Destination $nodeZip
}
$work = Join-Path $cache ([guid]::NewGuid().ToString('N'))
$archiveTemp = "$destination.partial"
try {
    New-Item -ItemType Directory -Path $work | Out-Null
    Expand-Archive -LiteralPath $nodeZip -DestinationPath $work
    $nodeRoot = Join-Path $work "node-v$nodeVersion-win-x64"
    if (-not (Test-Path -LiteralPath "$nodeRoot/node.exe" -PathType Leaf) -or -not (Test-Path -LiteralPath "$nodeRoot/node_modules/npm/bin/npm-cli.js" -PathType Leaf)) { throw 'Node.js 官方压缩包结构无效' }
    $app = Join-Path $work 'app'
    $nodeTarget = Join-Path $app 'node'
    $hostDir = Join-Path $app 'host'
    New-Item -ItemType Directory -Force -Path $nodeTarget, $hostDir | Out-Null
    Get-ChildItem -LiteralPath $nodeRoot -Force | Copy-Item -Destination $nodeTarget -Recurse -Force
    foreach ($file in @('server.cjs', 'security.cjs', 'public')) {
        $source = Join-Path $PSScriptRoot $file
        if (-not (Test-Path -LiteralPath $source)) { throw "缺少 ToolHelper Node-RED 宿主文件：$file" }
        Copy-Item -LiteralPath $source -Destination $hostDir -Recurse -Force
    }
    $manifest = @{ name = 'toolhelper-nodered-host'; version = '1.0.0'; private = $true; engines = @{ node = '22.x' }; dependencies = @{ express = '4.22.3'; 'node-red' = $NodeRedVersion; 'node-red-contrib-modbus' = '5.62.1'; 'node-red-node-serialport' = '2.0.3' } } | ConvertTo-Json -Depth 5
    Set-Content -LiteralPath (Join-Path $hostDir 'package.json') -Value $manifest -Encoding utf8
    $npm = Join-Path $nodeTarget 'node_modules/npm/bin/npm-cli.js'
    $node = Join-Path $nodeTarget 'node.exe'
    Write-Output 'PROGRESS|INSTALLING|0|0|正在从 npm 官方源安装 Node-RED 及运行依赖'
    Push-Location $hostDir
    try {
        & $node $npm install --omit=dev --ignore-scripts --no-audit --no-fund --loglevel=error --cache (Join-Path $cache 'npm-cache') --registry https://registry.npmjs.org
        if ($LASTEXITCODE -ne 0) { throw "npm install 失败，退出码 $LASTEXITCODE" }
    } finally { Pop-Location }
    $installed = Get-Content -LiteralPath (Join-Path $hostDir 'node_modules/node-red/package.json') -Raw | ConvertFrom-Json
    if ($installed.name -ne 'node-red' -or $installed.version -ne $NodeRedVersion) { throw 'Node-RED 安装版本与所选正式版本不一致' }
    & $node -e "require(process.argv[1]);require(process.argv[2]);require(process.argv[3]);require(process.argv[4]).autoDetect();require(process.argv[5]);console.log('NODERED_RUNTIME_OK')" (Join-Path $hostDir 'node_modules/node-red') (Join-Path $hostDir 'node_modules/express') (Join-Path $hostDir 'node_modules/node-red-contrib-modbus') (Join-Path $hostDir 'node_modules/@serialport/bindings-cpp') (Join-Path $hostDir 'node_modules/@openp4nr/modbus-serial')
    if ($LASTEXITCODE -ne 0) { throw 'Node-RED、串口原生绑定或Modbus依赖加载验证失败' }
    $lock = Get-Content -LiteralPath (Join-Path $hostDir 'package-lock.json') -Raw | ConvertFrom-Json
    $components = foreach ($entry in $lock.packages.PSObject.Properties | Sort-Object Name) {
        if (-not $entry.Name) { continue }
        $packagePath = Join-Path $hostDir $entry.Name
        $packageJson = Join-Path $packagePath 'package.json'
        if (Test-Path -LiteralPath $packageJson -PathType Leaf) {
            $info = Get-Content -LiteralPath $packageJson -Raw | ConvertFrom-Json
            [pscustomobject]@{ name = $info.name; version = $info.version; license = $entry.Value.license; source = $entry.Value.resolved; integrity = $entry.Value.integrity }
        }
    }
    @{ node = @{ version = $nodeVersion; sha256 = $nodeSha256; source = $nodeUrl }; packages = @($components) } | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $hostDir 'COMPONENTS.json') -Encoding utf8
    @"
Node-RED 运行环境依赖官方 Node.js 与 npm 包。
- Node.js: $nodeVersion (Windows x64)，来源 $nodeUrl，SHA-256 已校验。
- Node-RED: $NodeRedVersion，来源 npm 官方 registry。
- 全部 npm 依赖的版本、来源、完整性摘要和许可标识见 COMPONENTS.json；各包原始 LICENSE/NOTICE 文件保留在 node_modules 中。
- npm 安装脚本已禁用；ToolHelper 不会修改系统 Node.js/npm 或全局包。
"@ | Set-Content -LiteralPath (Join-Path $hostDir 'THIRD-PARTY-NOTICES.md') -Encoding utf8
    if (Test-Path -LiteralPath $archiveTemp) { Remove-Item -LiteralPath $archiveTemp -Force }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archiveRoot = Join-Path $work 'archive-root'
    New-Item -ItemType Directory -Path $archiveRoot | Out-Null
    Move-Item -LiteralPath $app -Destination (Join-Path $archiveRoot 'app')
    [IO.Compression.ZipFile]::CreateFromDirectory($archiveRoot, $archiveTemp, [IO.Compression.CompressionLevel]::Optimal, $false)
    Move-Item -LiteralPath $archiveTemp -Destination $destination -Force
    Write-Output 'NODE_RED_INSTALLER_OK'
} finally {
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $archiveTemp -Force -ErrorAction SilentlyContinue
}
