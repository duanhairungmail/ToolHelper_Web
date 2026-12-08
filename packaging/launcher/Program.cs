using System.Diagnostics;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Globalization;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace ToolHelperLauncher;

internal static class Program
{
    [STAThread]
    private static int Main(string[] args)
    {
        try
        {
            if (args.Length == 3 && args[0] == "--build-icon")
            {
                IconBuilder.Create(args[1], args[2]);
                return 0;
            }
            if (args.Length == 5 && args[0] == "--apply-update")
                return UpdateHelper.Run(args[1], args[2], int.Parse(args[3], CultureInfo.InvariantCulture), long.Parse(args[4], CultureInfo.InvariantCulture));
            ApplicationConfiguration.Initialize();
            using var runtime = new ManagedRuntime();
            if (string.Equals(Path.GetFileName(Environment.ProcessPath), "uninstall.exe", StringComparison.OrdinalIgnoreCase))
            {
                using var uninstallGate = new Mutex(false, ManagedRuntime.UninstallGate, out var first);
                if (!first) return 0;
                UpdateHelper.RequireSafeStartup(runtime.DataRoot);
                using var form = new UninstallForm(runtime);
                Application.Run(form);
            }
            else
            {
                using var launcherGate = new Mutex(false, ManagedRuntime.LauncherGate);
                bool ownsLauncherGate;
                try { ownsLauncherGate = launcherGate.WaitOne(0); }
                catch (AbandonedMutexException) { ownsLauncherGate = true; }
                if (Mutex.TryOpenExisting(ManagedRuntime.UninstallGate, out var uninstall))
                {
                    uninstall.Dispose();
                    if (ownsLauncherGate) launcherGate.ReleaseMutex();
                    MessageBox.Show("ToolHelper_Web 卸载窗口已打开，请先关闭该窗口。", "ToolHelper_Web");
                    return 1;
                }
                if (!ownsLauncherGate)
                {
                    using var running = runtime.FindOwnedProcess();
                    if (running != null && runtime.IsReadyAsync(running.Id, runtime.Version).GetAwaiter().GetResult())
                        ManagedRuntime.OpenBrowser();
                    else
                        MessageBox.Show("已有 ToolHelper_Web 启动器正在运行。请等待服务就绪，或使用任务栏通知区域的入口。", "ToolHelper_Web");
                    return 0;
                }
                try
                {
                    UpdateHelper.RequireSafeStartup(runtime.DataRoot);
                    using var launcher = new LauncherContext(runtime, args is ["--show-update"]);
                    Application.Run(launcher);
                }
                finally { launcherGate.ReleaseMutex(); }
            }
            return 0;
        }
        catch (Exception error)
        {
            if (args.Length != 0 && args is not ["--show-update"]) Console.Error.WriteLine(error);
            else MessageBox.Show(error.Message, "ToolHelper_Web", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
    }
}

internal sealed class ManagedRuntime : IDisposable
{
    private static readonly Uri BaseUri = new("http://127.0.0.1:18081/");
    public const string LauncherGate = @"Local\ToolHelper_Web.Launcher.18081";
    public const string UninstallGate = @"Local\ToolHelper_Web.Uninstall.18081";
    private readonly HttpClient http = new(new HttpClientHandler { UseProxy = false, AllowAutoRedirect = false })
        { Timeout = TimeSpan.FromSeconds(2) };
    private record Ownership(int Pid, long StartTimeUtc, string Executable, string Token, int LauncherPid = 0);
    private Ownership? ownership;
    public ManagedRuntime(string? root = null) => Root = Path.TrimEndingDirectorySeparator(root ?? AppContext.BaseDirectory);
    public string Root { get; }
    public string DataRoot { get; } = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ToolHelper_Web");
    public string Version
    {
        get
        {
            var value = File.ReadAllText(Path.Combine(Root, "VERSION")).Trim();
            return Regex.IsMatch(value, @"\A(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?\z")
                ? value : throw new IOException("发布包的 VERSION 文件无效，请重新解压。");
        }
    }
    private string JavaPath => Path.Combine(Root, "runtime", "jre", "bin", "javaw.exe");
    private string StatePath => Path.Combine(DataRoot, "state", "instance.json");
    public string ServiceLog => Path.Combine(DataRoot, "logs", "service.log");
    public string LauncherLog => Path.Combine(DataRoot, "logs", "launcher.log");

    public Process Start(out string version)
    {
        version = Version;
        var jar = Path.Combine(Root, "app", $"toolhelper-local-service-{version}.jar");
        if (!File.Exists(JavaPath) || !File.Exists(jar)) throw new IOException("随包 Java 或服务 JAR 缺失，请重新解压完整 ZIP。");
        ValidateNoReparsePath(Path.GetDirectoryName(StatePath)!);
        Directory.CreateDirectory(Path.GetDirectoryName(StatePath)!);
        Directory.CreateDirectory(Path.GetDirectoryName(ServiceLog)!);
        var token = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32));
        var start = new ProcessStartInfo(JavaPath) { UseShellExecute = false, CreateNoWindow = true, WorkingDirectory = Root };
        start.ArgumentList.Add("-jar");
        start.ArgumentList.Add(jar);
        start.ArgumentList.Add("--server.address=127.0.0.1");
        start.Environment["TOOLHELPER_PORT"] = "18081";
        start.Environment["TOOLHELPER_DATA_ROOT"] = Path.Combine(DataRoot, "data");
        start.Environment["TOOLHELPER_LOG_FILE"] = ServiceLog;
        start.Environment["TOOLHELPER_APP_VERSION"] = version;
        start.Environment["TOOLHELPER_INSTALL_ROOT"] = Root;
        start.Environment["TOOLHELPER_UPDATE_STATE_ROOT"] = Path.Combine(DataRoot, "state");
        start.Environment["TOOLHELPER_NODERED_INSTALLER"] = Path.Combine(Root, "runtime", "nodered", "install-runtime.ps1");
        start.Environment["TOOLHELPER_NODERED_ARTIFACT_ROOT"] = Path.Combine(DataRoot, "cache", "nodered", $"v{version}");
        start.Environment["TOOLHELPER_SHUTDOWN_TOKEN"] = token;
        var process = Process.Start(start) ?? throw new IOException("无法启动 Java 服务。");
        ownership = new Ownership(process.Id, process.StartTime.ToUniversalTime().Ticks, JavaPath, token);
        return process;
    }

    public void SaveOwnership(bool launcherReady = false)
    {
        // 同目录替换；若之前的启动器在写入时退出，不会留下半份有效的实例记录。
        var pending = StatePath + ".new";
        ValidateNoReparsePath(pending);
        if (ownership == null) throw new IOException("缺少 Java 进程归属记录。");
        ownership = ownership with { LauncherPid = launcherReady ? Environment.ProcessId : 0 };
        File.WriteAllText(pending, JsonSerializer.Serialize(ownership));
        File.Move(pending, StatePath, overwrite: true);
    }

    public Process? FindOwnedProcess()
    {
        ValidateNoReparsePath(StatePath);
        if (!File.Exists(StatePath)) return null;
        var saved = JsonSerializer.Deserialize<Ownership>(File.ReadAllText(StatePath));
        if (saved == null || !string.Equals(saved.Executable, JavaPath, StringComparison.OrdinalIgnoreCase)
                || string.IsNullOrWhiteSpace(saved.Token)) return null;
        Process process;
        try { process = Process.GetProcessById(saved.Pid); }
        catch (ArgumentException) { return null; }
        try
        {
            if (!process.HasExited && process.StartTime.ToUniversalTime().Ticks == saved.StartTimeUtc
                    && string.Equals(process.MainModule?.FileName, saved.Executable, StringComparison.OrdinalIgnoreCase))
            {
                // 保留进程句柄，接管的 Java 退出后仍可核实其退出码。
                _ = process.SafeHandle;
                ownership = saved;
                return process;
            }
        }
        catch (InvalidOperationException) when (process.HasExited) { /* 查询期间进程已经退出。 */ }
        catch { process.Dispose(); throw; }
        process.Dispose();
        return null;
    }

    public async Task<bool> IsReadyAsync(int pid, string version)
    {
        try
        {
            using var response = await http.GetAsync(new Uri(BaseUri, "internal/health"));
            if (!response.IsSuccessStatusCode) return false;
            using var json = JsonDocument.Parse(await response.Content.ReadAsStringAsync());
            var body = json.RootElement;
            return Matches(body, "application", "ToolHelper_Web") && Matches(body, "status", "READY")
                && Matches(body, "version", version) && Matches(body, "pid", pid.ToString(CultureInfo.InvariantCulture));
        }
        catch (HttpRequestException) { return false; }
        catch (TaskCanceledException) { return false; }
        catch (JsonException) { return false; }
    }

    private static bool Matches(JsonElement body, string key, string value) => body.ValueKind == JsonValueKind.Object
        && body.TryGetProperty(key, out var field) && field.ValueKind == JsonValueKind.String && field.GetString() == value;

    public static async Task<bool> PortOccupiedAsync()
    {
        try
        {
            using var client = new TcpClient();
            await client.ConnectAsync(IPAddress.Loopback, BaseUri.Port);
            return true;
        }
        catch (SocketException error) when (error.SocketErrorCode == SocketError.ConnectionRefused) { return false; }
    }

    public async Task StopAsync(Process process, bool requireReady = true)
    {
        if (process.HasExited) return;
        if (ownership == null || process.Id != ownership.Pid || (requireReady && !await IsReadyAsync(process.Id, Version)))
        {
            if (process.HasExited) return;
            throw new IOException("无法确认本机端口上的服务属于此发布目录，未向其他服务发送关闭请求。");
        }
        using var request = new HttpRequestMessage(HttpMethod.Post, new Uri(BaseUri, "internal/shutdown"));
        request.Headers.Add("X-ToolHelper-Shutdown", ownership.Token);
        using var response = await http.SendAsync(request);
        if (response.StatusCode != HttpStatusCode.Accepted) throw new IOException("服务未接受优雅停止请求。");
        using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(30));
        try { await process.WaitForExitAsync(timeout.Token); }
        catch (OperationCanceledException) { throw new IOException("等待 Java 服务退出超时，未强制结束进程。"); }
    }

    public void TryStartUpdateHelper(Process exitedService)
    {
        string handoffPath = Path.Combine(DataRoot, "state", "app-update-handoff.json");
        if (!File.Exists(handoffPath)) return;
        ValidateNoReparsePath(handoffPath);
        using var document = JsonDocument.Parse(File.ReadAllText(handoffPath));
        var body = document.RootElement;
        if (body.GetProperty("schemaVersion").GetInt32() != 1
                || ownership == null || exitedService.Id != ownership.Pid || !exitedService.HasExited || exitedService.ExitCode != 0
                || !UpdateHelper.MatchesService(body, ownership.Pid, ownership.Token, Version))
            throw new IOException("更新交接与本次正常退出的服务不匹配。");
        string taskId = body.GetProperty("taskId").GetString() ?? "";
        string version = body.GetProperty("version").GetString() ?? "";
        string digest = body.GetProperty("sha256").GetString() ?? "";
        string installRoot = body.GetProperty("installRoot").GetString() ?? "";
        if (!Guid.TryParseExact(taskId, "D", out _) || !Regex.IsMatch(version, @"\A(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\z")
                || !Regex.IsMatch(digest, @"\A[0-9a-f]{64}\z") || !string.Equals(Path.GetFullPath(installRoot).TrimEnd(Path.DirectorySeparatorChar), Root, StringComparison.OrdinalIgnoreCase))
            throw new IOException("更新交接身份不匹配，未修改安装文件。");
        string helperDirectory = Path.Combine(DataRoot, "update-helper");
        ValidateNoReparsePath(helperDirectory);
        Directory.CreateDirectory(helperDirectory);
        string helper = Path.Combine(helperDirectory, "ToolHelper_Web.exe");
        ValidateNoReparsePath(helper);
        File.Copy(Environment.ProcessPath!, helper, true);
        using var current = Process.GetCurrentProcess();
        using var ready = new EventWaitHandle(false, EventResetMode.ManualReset, UpdateHelper.ReadyEvent(taskId), out var created);
        if (!created) throw new IOException("更新交接已被占用。");
        var start = new ProcessStartInfo(helper) { UseShellExecute = false, WorkingDirectory = helperDirectory, CreateNoWindow = true };
        start.ArgumentList.Add("--apply-update"); start.ArgumentList.Add(taskId); start.ArgumentList.Add(Root);
        start.ArgumentList.Add(current.Id.ToString(CultureInfo.InvariantCulture));
        start.ArgumentList.Add(current.StartTime.ToUniversalTime().Ticks.ToString(CultureInfo.InvariantCulture));
        using var child = Process.Start(start) ?? throw new IOException("无法启动更新助手。");
        if (!ready.WaitOne(TimeSpan.FromSeconds(10))) throw new IOException("更新助手未确认交接，请检查启动器日志。");
        Log($"已交接应用更新 task={taskId} version={version}");
    }
    public void Log(string message, Exception? error = null)
    {
        try
        {
            var path = Path.Combine(DataRoot, "logs", "launcher.log");
            ValidateNoReparsePath(path);
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            File.AppendAllText(path, $"{DateTimeOffset.Now:O} {message} {error?.GetType().Name} {error?.Message}{Environment.NewLine}");
        }
        catch (Exception logError) when (logError is IOException or UnauthorizedAccessException) { Trace.TraceError(logError.Message); }
    }

    public static void OpenBrowser(bool showUpdate = false) => Process.Start(new ProcessStartInfo((showUpdate ? new Uri(BaseUri, "tools/version-update") : BaseUri).ToString()) { UseShellExecute = true })?.Dispose();

    // 从卷根开始逐层检查，拒绝目录联接、符号链接和其他重解析点。
    public static void ValidateNoReparsePath(string path)
    {
        for (string? current = path; current != null; current = Path.GetDirectoryName(current))
        {
            try
            {
                if ((File.GetAttributes(current) & FileAttributes.ReparsePoint) != 0)
                    throw new IOException($"发现链接或重解析点，已停止操作：{current}");
            }
            catch (FileNotFoundException) { /* 路径可以尚未创建，但仍需检查其父级。 */ }
            catch (DirectoryNotFoundException) { /* 同上。 */ }
        }
    }

    public void Dispose() => http.Dispose();
}

internal sealed class LauncherContext : ApplicationContext
{
    private readonly ManagedRuntime runtime;
    private readonly NotifyIcon tray;
    private readonly ContextMenuStrip menu = new();
    private readonly ToolStripItem open;
    private readonly System.Windows.Forms.Timer monitor = new() { Interval = 500 };
    private Process? service;
    private bool starting = true;
    private readonly bool showUpdate;
    private bool stopping;

    public LauncherContext(ManagedRuntime runtime, bool showUpdate = false)
    {
        this.runtime = runtime;
        this.showUpdate = showUpdate;
        open = menu.Items.Add("打开 ToolHelper_Web", null, (_, _) => Open());
        open.Enabled = false;
        menu.Items.Add("退出并停止本机服务", null, async (_, _) => await ExitAsync());
        tray = new NotifyIcon { Icon = Icon.ExtractAssociatedIcon(Environment.ProcessPath!) ?? SystemIcons.Application,
            Text = "ToolHelper_Web 正在启动", ContextMenuStrip = menu, Visible = true };
        tray.DoubleClick += (_, _) => Open();
        monitor.Tick += (_, _) => {
            if (starting || stopping || service is not { HasExited: true }) return;
            stopping = true;
            try { runtime.TryStartUpdateHelper(service); }
            catch (Exception error) { runtime.Log("更新交接失败，保持现有安装", error); MessageBox.Show(error.Message, "ToolHelper_Web 更新", MessageBoxButtons.OK, MessageBoxIcon.Warning); }
            ExitThread();
        };
        // 进入 WinForms 消息循环后再开始异步启动，确保托盘事件回到 UI 线程。
        Application.Idle += OnIdle;
    }

    private async void OnIdle(object? sender, EventArgs args)
    {
        Application.Idle -= OnIdle;
        try
        {
            var version = runtime.Version;
            service = runtime.FindOwnedProcess();
            if (service == null)
            {
                if (await ManagedRuntime.PortOccupiedAsync()) throw new IOException("本机 18081 端口已被占用；未启动或结束任何进程。");
                service = runtime.Start(out version);
                runtime.SaveOwnership();
            }
            else runtime.Log($"复用已验证的 Java 服务 PID={service.Id}");
            var elapsed = Stopwatch.StartNew();
            while (elapsed.Elapsed < TimeSpan.FromSeconds(45))
            {
                if (service.HasExited) throw new IOException($"Java 服务退出，退出码 {service.ExitCode}。");
                if (await runtime.IsReadyAsync(service.Id, version))
                {
                    // 仅托盘接管并确认服务就绪后，才允许 Java 发起下一次更新交接。
                    runtime.SaveOwnership(launcherReady: true);
                    tray.Text = "ToolHelper_Web 正在运行";
                    runtime.Log($"服务已就绪 PID={service.Id}");
                    open.Enabled = true;
                    Open(showUpdate);
                    return;
                }
                await Task.Delay(500);
            }
            throw new IOException("等待本机服务就绪超时。");
        }
        catch (Exception error)
        {
            runtime.Log("启动失败", error);
            if (service == null || service.HasExited) ExitThread();
            MessageBox.Show($"{error.Message}\n日志：{runtime.ServiceLog}", "ToolHelper_Web 启动失败", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            starting = false;
            if (service is { HasExited: false }) monitor.Start();
        }
    }

    private void Open(bool update = false)
    {
        if (!open.Enabled) return;
        try { ManagedRuntime.OpenBrowser(update); }
        catch (Exception error) { MessageBox.Show($"无法打开默认浏览器：{error.Message}", "ToolHelper_Web"); }
    }

    private async Task ExitAsync()
    {
        if (starting || stopping) return;
        stopping = true;
        try
        {
            if (service != null)
            {
                await runtime.StopAsync(service);
                try { runtime.TryStartUpdateHelper(service); }
                catch (Exception error) { runtime.Log("更新交接失败", error); MessageBox.Show(error.Message, "ToolHelper_Web 更新"); }
            }
            ExitThread();
        }
        catch (Exception error)
        {
            runtime.Log("退出失败", error);
            MessageBox.Show(error.Message, "ToolHelper_Web", MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
        finally { stopping = false; }
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) { monitor.Dispose(); tray.Dispose(); menu.Dispose(); service?.Dispose(); }
        base.Dispose(disposing);
    }
}

internal sealed class UninstallForm : Form
{
    private readonly ManagedRuntime runtime;
    private readonly CheckBox deleteData = new() { Text = "同时永久删除用户数据、日志和可选组件", AutoSize = true, Left = 16, Top = 24 };
    private readonly Button uninstall = new() { Text = "卸载", Left = 16, Top = 64, Width = 90 };
    private readonly Button cancel = new() { Text = "取消", Left = 116, Top = 64, Width = 90, DialogResult = DialogResult.Cancel };
    private bool busy;

    public UninstallForm(ManagedRuntime runtime)
    {
        this.runtime = runtime;
        Text = "卸载 ToolHelper_Web"; Width = 480; Height = 145; FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false; MinimizeBox = false; StartPosition = FormStartPosition.CenterScreen;
        Controls.Add(deleteData); Controls.Add(uninstall); Controls.Add(cancel); CancelButton = cancel;
        FormClosing += (_, e) => { if (busy) e.Cancel = true; };
        uninstall.Click += async (_, _) => await UninstallAsync();
    }

    private async Task UninstallAsync()
    {
        if (busy || MessageBox.Show(this, "确认卸载程序文件？默认保留用户数据。", Text,
                MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;
        var purge = deleteData.Checked;
        if (purge && MessageBox.Show(this, "确认永久删除全部用户数据、日志、外挂、Node-RED 流程和凭据？此操作不可撤销。", Text,
                MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;
        busy = true;
        uninstall.Enabled = cancel.Enabled = deleteData.Enabled = false;
        var complete = false;
        try
        {
            var current = Path.Combine(runtime.Root, "uninstall.exe");
            var remaining = ReadInstallFiles(current);
            if (purge && Directory.Exists(runtime.DataRoot)) ValidateDataTree(runtime.DataRoot);
            using var service = runtime.FindOwnedProcess();
            if (service != null) await runtime.StopAsync(service);
            else if (await ManagedRuntime.PortOccupiedAsync()) throw new IOException("18081 端口仍在使用，无法确认服务归属；请先关闭占用程序再卸载。");
            // 等待托盘进程自行退出；阻止卸载时另一个启动器重新打开 Java 文件。
            var elapsed = Stopwatch.StartNew();
            while (Mutex.TryOpenExisting(ManagedRuntime.LauncherGate, out var launcherGate))
            {
                launcherGate.Dispose();
                if (elapsed.Elapsed > TimeSpan.FromSeconds(5)) throw new IOException("请先退出 ToolHelper_Web 托盘程序，再重试卸载。");
                await Task.Delay(200);
            }
            // 所有路径均已预检；数据清理失败时保留完整程序，用户可安全重试卸载。
            if (purge && Directory.Exists(runtime.DataRoot)) Directory.Delete(runtime.DataRoot, recursive: true);
            foreach (var file in remaining)
            {
                ManagedRuntime.ValidateNoReparsePath(file);
                File.Delete(file);
            }
            var directories = remaining.Select(Path.GetDirectoryName).OfType<string>()
                .SelectMany(path => PackageParents(path)).Distinct(StringComparer.OrdinalIgnoreCase)
                .OrderByDescending(path => path.Length);
            foreach (var directory in directories)
            {
                ManagedRuntime.ValidateNoReparsePath(directory);
                if (Directory.Exists(directory) && !Directory.EnumerateFileSystemEntries(directory).Any()) Directory.Delete(directory);
            }
            var cleanup = ScheduleSelfCleanup(current);
            var outcome = purge ? "程序文件已卸载，用户数据已删除。" : "程序文件已卸载，用户数据已保留。";
            MessageBox.Show(this, outcome + (cleanup ? "\n关闭窗口后自动清理 uninstall.exe；如果仍有残留，可手动删除。" : $"\n请在关闭窗口后手动删除 {current}。"),
                Text, MessageBoxButtons.OK, MessageBoxIcon.Information);
            complete = true;
        }
        catch (Exception error)
        {
            MessageBox.Show(this, $"卸载未完成：{error.Message}", Text, MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            busy = false;
            uninstall.Enabled = cancel.Enabled = deleteData.Enabled = true;
            if (complete) Close();
        }
    }

    private string[] ReadInstallFiles(string current)
    {
        var manifest = Path.Combine(runtime.Root, "install-manifest.json");
        ManagedRuntime.ValidateNoReparsePath(manifest);
        using var document = JsonDocument.Parse(File.ReadAllText(manifest));
        if (document.RootElement.GetProperty("schemaVersion").GetInt32() != 1) throw new IOException("无法识别卸载清单版本。");
        var prefix = runtime.Root + Path.DirectorySeparatorChar;
        var files = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var entry in document.RootElement.GetProperty("files").EnumerateArray())
        {
            var relative = entry.GetString() ?? "";
            if (relative.Split('/').Any(part => part is "" or "." or ".." || part.EndsWith('.') || part.EndsWith(' ')
                    || part.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0)) throw new IOException("卸载清单含有无效路径。");
            var full = Path.GetFullPath(Path.Combine(runtime.Root, relative));
            if (!full.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) throw new IOException("卸载清单包含越界路径。");
            ManagedRuntime.ValidateNoReparsePath(full);
            files.Add(full);
        }
        if (!files.Remove(current) || !files.Remove(manifest)) throw new IOException("卸载清单缺少关键条目。");
        return [.. files, manifest];
    }

    private IEnumerable<string> PackageParents(string path)
    {
        for (string? directory = path; directory != null && !directory.Equals(runtime.Root, StringComparison.OrdinalIgnoreCase);
             directory = Path.GetDirectoryName(directory)) yield return directory;
    }

    private static void ValidateDataTree(string path)
    {
        ManagedRuntime.ValidateNoReparsePath(path);
        foreach (var entry in Directory.EnumerateFileSystemEntries(path))
        {
            ManagedRuntime.ValidateNoReparsePath(entry);
            if (Directory.Exists(entry)) ValidateDataTree(entry);
        }
    }

    private static bool ScheduleSelfCleanup(string path)
    {
        // 使用 Windows 自带 PowerShell，仅等待当前进程后清理这一个文件，不需要管理员权限。
        // 路径通过环境变量传递且 -LiteralPath 禁止将用户目录解释成命令或通配符。
        const string script = """
            $process = Get-Process -Id ([int]$env:TOOLHELPER_UNINSTALL_PID) -ErrorAction SilentlyContinue
            if ($process -and -not $process.WaitForExit(300000)) { exit 1 }
            $target = $env:TOOLHELPER_UNINSTALL_EXE
            if ([IO.Path]::GetFileName($target) -ine 'uninstall.exe') { exit 1 }
            for ($dir = $target; $dir; $dir = [IO.Path]::GetDirectoryName($dir)) {
                if ([IO.File]::GetAttributes($dir) -band [IO.FileAttributes]::ReparsePoint) { exit 1 }
            }
            Remove-Item -LiteralPath $target -ErrorAction Stop
            """;
        try
        {
            var exe = Path.Combine(Environment.SystemDirectory, "WindowsPowerShell", "v1.0", "powershell.exe");
            var start = new ProcessStartInfo(exe) { UseShellExecute = false, CreateNoWindow = true, WorkingDirectory = Environment.SystemDirectory };
            foreach (var arg in new[] { "-NoProfile", "-NonInteractive", "-EncodedCommand", Convert.ToBase64String(Encoding.Unicode.GetBytes(script)) })
                start.ArgumentList.Add(arg);
            start.Environment["TOOLHELPER_UNINSTALL_EXE"] = path;
            start.Environment["TOOLHELPER_UNINSTALL_PID"] = Environment.ProcessId.ToString(CultureInfo.InvariantCulture);
            using var helper = Process.Start(start);
            return helper != null;
        }
        catch (System.ComponentModel.Win32Exception) { return false; }
    }
}

internal static class IconBuilder
{
    public static void Create(string source, string destination)
    {
        using var original = new Bitmap(source);
        var sizes = new[] { 16, 24, 32, 48, 64, 128, 256 };
        var frames = new List<byte[]>();
        foreach (var size in sizes)
        {
            using var bitmap = new Bitmap(size, size, PixelFormat.Format32bppArgb);
            using (var graphics = Graphics.FromImage(bitmap))
            {
                graphics.Clear(Color.Transparent); graphics.InterpolationMode = InterpolationMode.HighQualityBicubic;
                graphics.SmoothingMode = SmoothingMode.HighQuality; graphics.PixelOffsetMode = PixelOffsetMode.HighQuality;
                graphics.DrawImage(original, new Rectangle(0, 0, size, size));
            }
            using var memory = new MemoryStream(); bitmap.Save(memory, ImageFormat.Png); frames.Add(memory.ToArray());
        }
        using var output = new BinaryWriter(File.Create(destination));
        output.Write((ushort)0); output.Write((ushort)1); output.Write((ushort)frames.Count);
        var offset = 6 + frames.Count * 16;
        for (var i = 0; i < frames.Count; i++)
        {
            var size = sizes[i]; output.Write((byte)(size == 256 ? 0 : size)); output.Write((byte)(size == 256 ? 0 : size));
            output.Write((byte)0); output.Write((byte)0); output.Write((ushort)1); output.Write((ushort)32);
            output.Write(frames[i].Length); output.Write(offset); offset += frames[i].Length;
        }
        foreach (var frame in frames) output.Write(frame);
    }
}
