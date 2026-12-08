param(
    [string]$Version,
    [string]$JdkHome = $env:JAVA_HOME,
    [switch]$AllowDirty
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$releaseRoot = Join-Path $repo 'release'
if ([string]::IsNullOrWhiteSpace($JdkHome)) { throw '需要 JDK 21；请设置 JAVA_HOME 或使用 -JdkHome。' }
if ([string]::IsNullOrWhiteSpace($Version)) { $Version = (Get-Content -LiteralPath (Join-Path $repo 'VERSION') -Raw).Trim() }
if ($Version -notmatch '^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$') { throw "版本号格式不合法：$Version" }
$javaExe = Join-Path $JdkHome 'bin/java.exe'
$javacExe = Join-Path $JdkHome 'bin/javac.exe'
if (-not (Test-Path -LiteralPath $javaExe) -or -not (Test-Path -LiteralPath $javacExe)) { throw '指定目录不是完整 JDK。' }
$javaVersion = (& $javaExe -version 2>&1 | Select-Object -First 1).ToString()
if ($javaVersion -notmatch 'version "21\.') { throw "发布构建要求 Java 21，检测到：$javaVersion" }
$javacVersion = (& $javacExe -version 2>&1 | Select-Object -First 1).ToString()
if ($javacVersion -notmatch '^javac 21\.') { throw "发布构建要求 JDK 21，检测到：$javacVersion" }
if (-not [Environment]::Is64BitOperatingSystem -or $env:OS -ne 'Windows_NT') { throw '发布包仅支持 Windows x64。' }
foreach ($requiredPath in @('package-lock.json', 'backend-java/pom.xml', 'public/logo.png', 'LICENSE', 'packaging/launcher/ToolHelperLauncher.csproj', 'backend-java/src/main/resources/application.yml')) {
    if (-not (Test-Path -LiteralPath (Join-Path $repo $requiredPath) -PathType Leaf)) { throw "缺少发布必需文件：$requiredPath" }
}
$gitStatus = @(git -C $repo status --porcelain --untracked-files=all)
if ($LASTEXITCODE -ne 0) { throw '无法读取 Git 工作树状态。' }
$workingTreeDirty = $gitStatus.Count -gt 0
if ($workingTreeDirty -and -not $AllowDirty) { throw '正式发布要求干净工作树。若要构建本地候选包，请显式添加 -AllowDirty。' }
$commit = (& git -C $repo rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($commit)) { throw '无法读取当前 Git 提交号。' }
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { throw '未找到 npm。' }
if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) { throw '未找到 Maven。' }
if (-not (Get-Command dotnet -ErrorAction SilentlyContinue)) { throw '未找到 .NET SDK（用于构建 Windows 启动器）。' }
if ($PSVersionTable.PSVersion.Major -lt 7) { throw '发布脚本需要 PowerShell 7 或更高版本。' }
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { throw '未找到 Node.js。' }

New-Item -ItemType Directory -Force -Path $releaseRoot | Out-Null
$zipPath = Join-Path $releaseRoot "ToolHelper_Web_v$Version.zip"
$hashPath = "$zipPath.sha256"
$manifestPath = Join-Path $releaseRoot "ToolHelper_Web_v$Version-manifest.json"
if ((Test-Path -LiteralPath $zipPath) -or (Test-Path -LiteralPath $hashPath) -or (Test-Path -LiteralPath $manifestPath)) {
    throw "版本 $Version 的输出已存在。为避免覆盖，先人工归档或移走 release 目录中的同版本成品。"
}
$stageParent = Join-Path $env:TEMP ("toolhelper-release-" + [guid]::NewGuid().ToString('N'))
$candidateZipPath = Join-Path $stageParent "ToolHelper_Web_v$Version.zip"
$candidateHashPath = "$candidateZipPath.sha256"
$candidateManifestPath = "$candidateZipPath-manifest.json"
$stage = Join-Path $stageParent 'ToolHelper_Web'
$runtimeDownload = Join-Path $stageParent 'runtime-download'
$launcherOut = Join-Path $stageParent 'launcher'
New-Item -ItemType Directory -Force -Path $stage, $runtimeDownload, $launcherOut | Out-Null
$previousConsoleEncoding = [Console]::OutputEncoding
try {
    # 双击批处理时控制台可能使用本地代码页；Node.js 和 Maven 的构建日志按 UTF-8 读取。
    [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
    Write-Host '[1/8] 使用 lockfile 安装依赖、测试并构建前端'
    Push-Location $repo
    try {
        npm ci
        if ($LASTEXITCODE -ne 0) { throw 'npm ci 失败。' }
        $frontendTestOutput = @(& npm test 2>&1)
        $frontendTestExitCode = $LASTEXITCODE
        $frontendTestOutput | ForEach-Object { Write-Host $_ }
        if ($frontendTestExitCode -ne 0) { throw 'npm test 失败。' }
        $frontendSummaryPattern = '^(?:[^\x00-\x7F]\S*?\s*)?(?<summary>tests [1-9][0-9]*)\s*$'
        $frontendTestSummary = $frontendTestOutput | ForEach-Object {
            if ($_.ToString().Trim() -match $frontendSummaryPattern) { $Matches.summary }
        } | Select-Object -Last 1
        if (-not $frontendTestSummary) { throw '无法从 npm test 输出中读取测试摘要。' }
        # 前端使用实际发布版本，与 JAR 及 ZIP 保持一致。
        $previousFrontendVersion = $env:VITE_TOOLHELPER_VERSION
        try {
            $env:VITE_TOOLHELPER_VERSION = $Version
            npm run build
            if ($LASTEXITCODE -ne 0) { throw 'npm run build 失败。' }
        } finally {
            $env:VITE_TOOLHELPER_VERSION = $previousFrontendVersion
        }
    } finally { Pop-Location }

    Write-Host '[2/8] Java 测试与打包'
    $env:JAVA_HOME = $JdkHome
    mvn -f (Join-Path $repo 'backend-java/pom.xml') package "-Drevision=$Version" '-DskipTests=false' '-Dmaven.test.skip=false'
    if ($LASTEXITCODE -ne 0) { throw 'Maven 测试或打包失败。' }
    $jarPath = Join-Path $repo "backend-java/target/toolhelper-local-service-$Version.jar"
    if (-not (Test-Path -LiteralPath $jarPath)) { throw "未生成版本匹配的 Java JAR：$jarPath" }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $jarArchive = [IO.Compression.ZipFile]::OpenRead($jarPath)
    try {
        $jarEntries = @($jarArchive.Entries | ForEach-Object FullName)
        foreach ($entry in @('BOOT-INF/classes/static/index.html', 'BOOT-INF/classes/application.yml', 'META-INF/maven/com.toolhelper/toolhelper-local-service/pom.properties')) {
            if ($jarEntries -notcontains $entry) { throw "Java JAR 缺少预期文件：$entry" }
        }
        $propertiesEntry = $jarArchive.GetEntry('META-INF/maven/com.toolhelper/toolhelper-local-service/pom.properties')
        $propertiesReader = [IO.StreamReader]::new($propertiesEntry.Open())
        try { $jarProperties = $propertiesReader.ReadToEnd() } finally { $propertiesReader.Dispose() }
        if ($jarProperties -notmatch "(?m)^version=$([regex]::Escape($Version))$") { throw "JAR 内 Maven 版本与发布版本 $Version 不一致。" }
    } finally { $jarArchive.Dispose() }

    Write-Host '[3/8] 获取并校验 Temurin Java 21 JRE'
    $api = 'https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&heap_size=normal&image_type=jre&jvm_impl=hotspot&os=windows&page_size=1&project=jdk&vendor=eclipse'
    $assetList = Invoke-RestMethod -Uri $api -Method Get -TimeoutSec 45
    $pkg = $assetList[0].binary.package
    $jreUri = $null
    if (-not [Uri]::TryCreate($pkg.link, [UriKind]::Absolute, [ref]$jreUri) -or $jreUri.Scheme -ne 'https' -or $jreUri.Host -ne 'github.com' -or $pkg.name -notmatch '\.zip$' -or $pkg.checksum -notmatch '^[a-fA-F0-9]{64}$' -or -not $assetList[0].version.semver) { throw 'Adoptium 返回的 JRE 发行信息不完整。' }
    $jreZip = Join-Path $runtimeDownload $pkg.name
    Invoke-WebRequest -Uri $pkg.link -OutFile $jreZip -TimeoutSec 900
    $actualJreSha = (Get-FileHash -LiteralPath $jreZip -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actualJreSha -ne $pkg.checksum.ToLowerInvariant()) { throw 'Temurin JRE SHA-256 校验失败。' }
    $jreExtract = Join-Path $runtimeDownload 'extracted'
    Expand-Archive -LiteralPath $jreZip -DestinationPath $jreExtract
    $jreHome = Get-ChildItem -LiteralPath $jreExtract -Directory | Where-Object { Test-Path (Join-Path $_.FullName 'bin/javaw.exe') } | Select-Object -First 1
    if (-not $jreHome) { throw 'Temurin ZIP 中未找到 Windows x64 Java Runtime。' }
    $runtimeRoot = Join-Path $stage 'runtime/jre'
    New-Item -ItemType Directory -Force -Path $runtimeRoot | Out-Null
    Copy-Item -Path (Join-Path $jreHome.FullName '*') -Destination $runtimeRoot -Recurse -Force

    Write-Host '[4/8] 构建带 Logo 的启动器和卸载入口'
    $launcherProject = Join-Path $repo 'packaging/launcher/ToolHelperLauncher.csproj'
    dotnet build $launcherProject -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true
    if ($LASTEXITCODE -ne 0) { throw 'Windows 启动器构建失败。' }
    $launcherDll = Join-Path $repo 'packaging/launcher/bin/Release/net8.0-windows/win-x64/ToolHelper_Web.dll'
    $iconPath = Join-Path $stageParent 'ToolHelper_Web.ico'
    & dotnet $launcherDll --build-icon (Join-Path $repo 'public/logo.png') $iconPath
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $iconPath)) { throw '无法从 public/logo.png 生成启动器 ICO。' }
    dotnet publish $launcherProject -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true "-p:ApplicationIcon=$iconPath" -o $launcherOut
    if ($LASTEXITCODE -ne 0) { throw '启动器发布失败。' }
    Copy-Item -LiteralPath (Join-Path $launcherOut 'ToolHelper_Web.exe') -Destination (Join-Path $stage 'ToolHelper_Web.exe')
    Copy-Item -LiteralPath (Join-Path $launcherOut 'ToolHelper_Web.exe') -Destination (Join-Path $stage 'uninstall.exe')
    New-Item -ItemType Directory -Force -Path (Join-Path $stage 'app') | Out-Null
    Copy-Item -LiteralPath $jarPath -Destination (Join-Path $stage 'app')
    # 只随主程序携带受信任的宿主/安全桥接代码；Node.js 与 Node-RED 仍由用户按需从官方源获取。
    $nodeRedSupport = Join-Path $stage 'runtime/nodered'
    New-Item -ItemType Directory -Force -Path $nodeRedSupport | Out-Null
    foreach ($supportFile in @('install-runtime.ps1', 'server.cjs', 'security.cjs', 'public')) {
        Copy-Item -LiteralPath (Join-Path $repo "runtime-nodered/$supportFile") -Destination $nodeRedSupport -Recurse
    }
    Copy-Item -LiteralPath (Join-Path $repo 'LICENSE') -Destination (Join-Path $stage 'LICENSE')
    New-Item -ItemType Directory -Force -Path (Join-Path $stage 'licenses') | Out-Null
    # 发行包布局随 Temurin 构建而异；完整保留原始 JRE，校验其中实际附带的法律文件。
    if (-not (Test-Path -LiteralPath (Join-Path $runtimeRoot 'LICENSE') -PathType Leaf) -and
        -not (Test-Path -LiteralPath (Join-Path $runtimeRoot 'legal/java.base/LICENSE') -PathType Leaf)) {
        throw 'Temurin JRE 缺少许可文件，拒绝生成发布包。'
    }
    $launcherBuild = Split-Path -Parent $launcherDll
    $launcherDeps = Get-Content -LiteralPath (Join-Path $launcherBuild 'ToolHelper_Web.deps.json') -Raw | ConvertFrom-Json -AsHashtable
    $launcherAssets = Get-Content -LiteralPath (Join-Path (Split-Path -Parent $launcherProject) 'obj/project.assets.json') -Raw | ConvertFrom-Json -AsHashtable
    foreach ($packId in @('Microsoft.NETCore.App.Runtime.win-x64', 'Microsoft.WindowsDesktop.App.Runtime.win-x64')) {
        $packKey = @($launcherDeps.libraries.Keys | Where-Object { $_ -like "runtimepack.$packId/*" })
        if ($packKey.Count -ne 1) { throw "无法确认 .NET 运行时包版本：$packId" }
        $packRelative = $packKey[0].Substring('runtimepack.'.Length).ToLowerInvariant()
        $pack = $launcherAssets.packageFolders.Keys | ForEach-Object { Join-Path $_ $packRelative } |
            Where-Object { Test-Path -LiteralPath $_ -PathType Container } | Select-Object -First 1
        if (-not $pack) { throw "找不到 .NET 运行时包许可：$packId" }
        $legalFiles = @(Get-ChildItem -LiteralPath $pack -File | Where-Object Name -Match '^(LICENSE|THIRD-PARTY-NOTICES)(\.TXT)?$')
        if (-not ($legalFiles | Where-Object Name -Match '^LICENSE')) { throw "运行时包缺少许可：$packId" }
        foreach ($file in $legalFiles) {
            Copy-Item -LiteralPath $file.FullName -Destination (Join-Path $stage "licenses/$packId-$($file.Name)")
        }
    }
    @"
ToolHelper_Web 第三方运行时说明

- Java 运行时：Eclipse Temurin 21（Windows x64，版本与 SHA-256 记录在发行清单中）；保留原始运行时目录和其中随附的法律文件，见 runtime/jre。
- Windows 启动器：.NET 8 self-contained 发布；随附 .NET Core 与 Windows Desktop Runtime 的许可文件。
- ToolHelper_Web 项目许可见 LICENSE。
- Node-RED 运行组件不包含在主 ZIP；ToolHelper 按需从 Node.js 官方站点和 npm 官方源获取，ZIP 仅携带宿主和安全桥接代码。
"@ | Set-Content -LiteralPath (Join-Path $stage 'licenses/THIRD-PARTY-NOTICES.md') -Encoding utf8
    @"
ToolHelper_Web v$Version

1. 将本 ZIP 解压到你有写入权限的专用目录。
2. 双击 ToolHelper_Web.exe。程序会启动本机服务并打开默认浏览器。
3. 退出时右键任务栏通知区域的 ToolHelper_Web 图标，选择“退出并停止本机服务”。
4. Node-RED、远程连接和数据库外挂不预装；在对应工具页面按需初始化/下载。
5. 双击 uninstall.exe 可卸载程序。默认保留用户数据；彻底删除数据为单独确认的不可逆操作。

首发支持 Windows x64。应用数据及日志位于 %LOCALAPPDATA%\ToolHelper_Web。Node-RED 首次安装需要联网；ToolHelper 会从 nodejs.org 获取带 SHA-256 校验的私有 Node.js 运行时，并从 npm 官方源安装最新版正式 Node-RED。
"@ | Set-Content -LiteralPath (Join-Path $stage 'README.txt') -Encoding utf8
    Set-Content -LiteralPath (Join-Path $stage 'VERSION') -Value $Version -Encoding ascii

    Write-Host '[5/8] 生成卸载白名单清单'
    $packageFiles = @(Get-ChildItem -LiteralPath $stage -Recurse -Force -File | ForEach-Object { $_.FullName.Substring($stage.Length + 1).Replace('\', '/') })
    $packageFiles += 'install-manifest.json'
    @{ schemaVersion = 1; files = @($packageFiles | Sort-Object -Unique) } | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $stage 'install-manifest.json') -Encoding utf8

    $surefireFiles = @(Get-ChildItem -LiteralPath (Join-Path $repo 'backend-java/target/surefire-reports') -Filter 'TEST-*.xml' -File -ErrorAction Stop)
    $javaTestSuites = @($surefireFiles | ForEach-Object { [xml](Get-Content -LiteralPath $_.FullName -Raw) })
    if ($surefireFiles.Count -eq 0) { throw 'Maven 未生成 Surefire 测试报告。' }
    $suiteStats = @($javaTestSuites | ForEach-Object { $_.DocumentElement })
    $javaTestSummary = [ordered]@{ suites = $suiteStats.Count; tests = (($suiteStats | ForEach-Object { [int]$_.GetAttribute('tests') } | Measure-Object -Sum).Sum); failures = (($suiteStats | ForEach-Object { [int]$_.GetAttribute('failures') } | Measure-Object -Sum).Sum); errors = (($suiteStats | ForEach-Object { [int]$_.GetAttribute('errors') } | Measure-Object -Sum).Sum); skipped = (($suiteStats | ForEach-Object { [int]$_.GetAttribute('skipped') } | Measure-Object -Sum).Sum) }
    if ($javaTestSummary.failures -ne 0 -or $javaTestSummary.errors -ne 0) { throw 'Java 测试报告显示失败或错误。' }

    Write-Host '[6/8] 生成版本与来源 manifest'
    $manifest = [ordered]@{
        schemaVersion = 1; product = 'ToolHelper_Web'; version = $Version; platform = 'win-x64'
        commit = $commit; workingTreeDirty = $workingTreeDirty; builtAtUtc = [DateTime]::UtcNow.ToString('O')
        buildEnvironment = [ordered]@{ os = [Environment]::OSVersion.VersionString; architecture = 'x64'; node = (& node --version); npm = (& npm --version); java = $javaVersion; javac = $javacVersion; maven = ((& mvn -version | Select-Object -First 1).ToString()); dotnet = (& dotnet --version); powershell = $PSVersionTable.PSVersion.ToString() }
        tests = [ordered]@{ frontend = $frontendTestSummary; java = $javaTestSummary }
        jre = [ordered]@{ vendor = 'Eclipse Temurin'; version = $assetList[0].version.semver; openjdkVersion = $assetList[0].version.openjdk_version; archive = $pkg.name; sha256 = $actualJreSha }
    }

    Write-Host '[7/8] 生成 ZIP、SHA-256 并自检包内容'
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::CreateFromDirectory($stage, $candidateZipPath, [IO.Compression.CompressionLevel]::Optimal, $true)
    $archive = [IO.Compression.ZipFile]::OpenRead($candidateZipPath)
    try {
        $names = @($archive.Entries | ForEach-Object { $_.FullName.Replace('\', '/') })
        foreach ($required in @('ToolHelper_Web/ToolHelper_Web.exe', 'ToolHelper_Web/uninstall.exe', 'ToolHelper_Web/VERSION', 'ToolHelper_Web/README.txt', 'ToolHelper_Web/install-manifest.json', 'ToolHelper_Web/runtime/jre/bin/javaw.exe', "ToolHelper_Web/app/toolhelper-local-service-$Version.jar")) {
            if ($names -notcontains $required) { throw "ZIP 缺少必需文件：$required" }
        }
        $zipFiles = @($archive.Entries | Where-Object Name | ForEach-Object { $_.FullName.Replace('\', '/').Substring('ToolHelper_Web/'.Length) })
        if (Compare-Object @($packageFiles | Sort-Object) @($zipFiles | Sort-Object)) { throw 'ZIP 文件与卸载清单不一致。' }
        if ($names | Where-Object { $_ -match '(^|/)(\.env|node_modules|\.runtime|target)/|(^|/)\.env(\.|$)' }) { throw 'ZIP 中发现禁止的开发或环境文件。' }
        foreach ($entry in $archive.Entries | Where-Object Name) {
            $entryStream = $entry.Open()
            try { $entryStream.CopyTo([IO.Stream]::Null) } finally { $entryStream.Dispose() }
        }
        $zipEntryCount = $archive.Entries.Count
        $zipExpandedBytes = ($archive.Entries | Measure-Object -Property Length -Sum).Sum
    } finally { $archive.Dispose() }
    $manifest.zip = [ordered]@{ entries = $zipEntryCount; expandedBytes = $zipExpandedBytes }
    $manifest | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $candidateManifestPath -Encoding utf8
    $hash = (Get-FileHash -LiteralPath $candidateZipPath -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-Content -LiteralPath $candidateHashPath -Value "$hash  $(Split-Path $zipPath -Leaf)" -Encoding ascii
    $published = [System.Collections.Generic.List[string]]::new()
    try {
        Move-Item -LiteralPath $candidateZipPath -Destination $zipPath
        $published.Add($zipPath)
        Move-Item -LiteralPath $candidateHashPath -Destination $hashPath
        $published.Add($hashPath)
        Move-Item -LiteralPath $candidateManifestPath -Destination $manifestPath
        $published.Add($manifestPath)
    } catch {
        foreach ($publishedPath in $published) { Remove-Item -LiteralPath $publishedPath -Force -ErrorAction SilentlyContinue }
        throw
    }

    Write-Host '[8/8] 发布候选产物已生成'
    Write-Output "PACKAGE_OK zip=$zipPath sizeBytes=$((Get-Item -LiteralPath $zipPath).Length) sha256=$hash manifest=$manifestPath"
    Write-Output "TESTS_OK frontend=$frontendTestSummary javaTests=$($javaTestSummary.tests) javaFailures=$($javaTestSummary.failures) javaErrors=$($javaTestSummary.errors) javaSkipped=$($javaTestSummary.skipped)"
} finally {
    try {
        if (Test-Path -LiteralPath $stageParent) {
            $resolved = (Resolve-Path -LiteralPath $stageParent).Path
            $tempRoot = [IO.Path]::GetFullPath($env:TEMP).TrimEnd('\') + '\'
            if (-not $resolved.StartsWith($tempRoot, [StringComparison]::OrdinalIgnoreCase)) { throw "拒绝清理临时目录外路径：$resolved" }
            Remove-Item -LiteralPath $resolved -Recurse -Force -ErrorAction Stop
        }
    } finally { [Console]::OutputEncoding = $previousConsoleEncoding }
}
