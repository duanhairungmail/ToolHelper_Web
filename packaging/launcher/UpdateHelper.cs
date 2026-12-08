using System.Diagnostics;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace ToolHelperLauncher;

/// <summary>在安装目录外运行的事务更新器；只应用 Java 已校验且由当前启动器交接的 ZIP。</summary>
internal static class UpdateHelper
{
    public const string UpdateGate = @"Local\ToolHelper_Web.Update.18081";
    private const string HandoffName = "app-update-handoff.json";
    private const string JournalName = "app-update-transaction.json";
    private static readonly string DataRoot = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ToolHelper_Web");

    public static string ReadyEvent(string id) => @"Local\ToolHelper_Web.Update.Ready." + id;

    public static bool MatchesService(JsonElement data, int pid, string token, string version)
    {
        var age = DateTimeOffset.UtcNow - data.GetProperty("createdAt").GetDateTimeOffset();
        return age >= TimeSpan.FromSeconds(-5) && age < TimeSpan.FromMinutes(2)
            && data.GetProperty("servicePid").GetInt64() == pid && data.GetProperty("oldVersion").GetString() == version
            && CryptographicOperations.FixedTimeEquals(Convert.FromHexString(data.GetProperty("serviceProof").GetString()!),
                SHA256.HashData(System.Text.Encoding.UTF8.GetBytes(token)));
    }

    public static void RequireSafeStartup(string dataRoot)
    {
        if (Mutex.TryOpenExisting(UpdateGate, out var gate))
        {
            gate.Dispose();
            throw new IOException("正在应用更新，请等待启动器重新打开工作台。");
        }
        string state = Path.Combine(dataRoot, "state");
        if (File.Exists(Path.Combine(state, HandoffName)))
            throw new IOException("上次更新交接未完成，请核对启动器日志和安装目录后手动恢复。");
        string journal = Path.Combine(state, JournalName);
        if (!File.Exists(journal)) return;
        using var doc = ReadJson(journal);
        if (doc.RootElement.GetProperty("phase").GetString() is not ("COMMITTED" or "ROLLED_BACK" or "FAILED"))
            throw new IOException("上次更新事务需人工恢复。请保留备份并查看启动器日志。");
    }

    public static int Run(string taskId, string root, int parentPid, long parentTicks)
    {
        string state = Path.Combine(DataRoot, "state");
        string handoff = Path.Combine(state, HandoffName);
        string? stage = null, backup = null;
        bool ownsStage = false, ownsBackup = false;
        bool authorized = false, transactionStarted = false, restart = false, committed = false;
        string oldVersion = "", version = "";
        using var runtime = new ManagedRuntime(root);
        using var updateGate = new Mutex(false, UpdateGate, out var first);
        if (!first) return 1;
        try
        {
            if (!Guid.TryParseExact(taskId, "D", out _) || !Path.IsPathFullyQualified(root)
                || !Path.GetFullPath(root).Equals(root, StringComparison.OrdinalIgnoreCase)
                || new DriveInfo(Path.GetPathRoot(root)!).DriveType != DriveType.Fixed
                || root.Equals(Path.GetPathRoot(root), StringComparison.OrdinalIgnoreCase))
                throw new IOException("安装目录或任务身份无效。");
            string helper = Path.Combine(DataRoot, "update-helper", "ToolHelper_Web.exe");
            if (!string.Equals(Environment.ProcessPath, helper, StringComparison.OrdinalIgnoreCase))
                throw new IOException("更新助手必须由安装启动器交接。");
            var launcherPath = SafePath(root, "ToolHelper_Web.exe");
            using var parent = Process.GetProcessById(parentPid);
            if (parent.StartTime.ToUniversalTime().Ticks != parentTicks
                || !string.Equals(parent.MainModule?.FileName, launcherPath, StringComparison.OrdinalIgnoreCase))
                throw new IOException("无法验证原启动器身份。");
            using var doc = ReadJson(handoff);
            var data = doc.RootElement;
            using var ownerDoc = ReadJson(Path.Combine(state, "instance.json"));
            var owner = ownerDoc.RootElement;
            ManagedRuntime.ValidateNoReparsePath(Path.Combine(root, "VERSION"));
            oldVersion = runtime.Version;
            version = data.GetProperty("version").GetString() ?? "";
            string digest = data.GetProperty("sha256").GetString() ?? "";
            if (data.GetProperty("schemaVersion").GetInt32() != 1 || data.GetProperty("taskId").GetString() != taskId
                || !root.Equals(data.GetProperty("installRoot").GetString(), StringComparison.OrdinalIgnoreCase)
                || !MatchesService(data, owner.GetProperty("Pid").GetInt32(), owner.GetProperty("Token").GetString()!, oldVersion)
                || Compare(version, oldVersion) <= 0 || !Regex.IsMatch(digest, @"\A[0-9a-f]{64}\z"))
                throw new IOException("更新交接身份或版本验证失败。");
            using (var ready = EventWaitHandle.OpenExisting(ReadyEvent(taskId))) ready.Set();
            if (!parent.WaitForExit(30000)) throw new IOException("等待原启动器退出超时。");
            using var launcherGate = new Mutex(false, ManagedRuntime.LauncherGate);
            if (!launcherGate.WaitOne(0)) throw new IOException("另一个启动器正在运行。");
            if (Mutex.TryOpenExisting(ManagedRuntime.UninstallGate, out var uninstall))
            {
                uninstall.Dispose();
                throw new IOException("卸载正在运行。");
            }
            if (ManagedRuntime.PortOccupiedAsync().GetAwaiter().GetResult()) throw new IOException("本机端口仍被占用。");
            authorized = true;
            string taskRoot = Path.Combine(DataRoot, "data", "app-update", taskId);
            string zipPath = SafePath(taskRoot, $"ToolHelper_Web_v{version}.zip");
            stage = Path.Combine(root, $".toolhelper-update-stage-{taskId}");
            backup = Path.Combine(root, $".toolhelper-update-backup-{taskId}");
            if (Exists(stage) || Exists(backup)) throw new IOException("发现残留更新目录。");
            List<string> newFiles;
            using (var zip = File.OpenRead(zipPath))
            {
                if (zip.Length > (1L << 30) || !CryptographicOperations.FixedTimeEquals(Convert.FromHexString(digest), SHA256.HashData(zip)))
                    throw new IOException("更新包摘要复核失败。");
                zip.Position = 0;
                ownsStage = true;
                newFiles = ExtractPackage(zip, stage, version);
            }
            var oldFiles = ReadManagedFiles(SafePath(root, "install-manifest.json"), oldVersion);
            CheckTargets(root, oldFiles, newFiles);
            long backupBytes = oldFiles.Sum(file => new FileInfo(SafePath(root, file)).Length);
            long incomingBytes = newFiles.Sum(file => new FileInfo(SafePath(stage, file)).Length);
            if (new DriveInfo(Path.GetPathRoot(root)!).AvailableFreeSpace < checked(backupBytes + incomingBytes + (64L << 20)))
                throw new IOException("安装磁盘空间不足，无法保留回滚副本。");
            Directory.CreateDirectory(backup);
            ownsBackup = true;
            foreach (string file in oldFiles) CopyFile(SafePath(root, file), SafePath(backup, file));
            WriteJournal(state, taskId, "BACKED_UP", root, oldVersion, version, backup);
            transactionStarted = true;
            Process? service = null;
            var changes = new List<string>();
            try
            {
                WriteJournal(state, taskId, "REPLACING", root, oldVersion, version, backup);
                ReplaceFiles(root, stage, oldFiles, newFiles, changes);
                WriteJournal(state, taskId, "AWAITING_HEALTH", root, oldVersion, version, backup);
                if (ManagedRuntime.PortOccupiedAsync().GetAwaiter().GetResult()) throw new IOException("本机端口被占用。");
                service = runtime.Start(out var actual);
                runtime.SaveOwnership();
                if (actual != version || !WaitForHealth(runtime, service, version)) throw new IOException("新版本未通过健康检查。");
                WriteJournal(state, taskId, "COMMITTED", root, oldVersion, version, backup);
                committed = true;
            }
            catch (Exception error)
            {
                runtime.Log("应用更新失败，开始回滚", error);
                WriteJournal(state, taskId, "ROLLING_BACK", root, oldVersion, version, backup);
                if (service is { HasExited: false }) runtime.StopAsync(service, requireReady: false).GetAwaiter().GetResult();
                RestoreFiles(root, backup, oldFiles, changes);
                WriteJournal(state, taskId, "ROLLED_BACK", root, oldVersion, version, backup);
            }
            finally { service?.Dispose(); }
            SaveResult(state, taskId);
            File.Delete(handoff);
            restart = true;
            TryCleanup(runtime, stage, root);
            TryCleanup(runtime, SafePath(taskRoot, "package"), taskRoot);
            try { File.Delete(zipPath); } catch (IOException error) { runtime.Log("ZIP 暂存清理失败", error); }
            if (committed) PruneBackups(runtime, state, root, taskId);
            else TryCleanup(runtime, backup, root);
            launcherGate.ReleaseMutex();
        }
        catch (Exception error)
        {
            runtime.Log($"更新任务 {taskId} 未完成", error);
            // 交接已接受但尚未开始事务时，恢复旧版启动入口。
            if (authorized && !transactionStarted)
            {
                try
                {
                    WriteJournal(state, taskId, "FAILED", root, oldVersion, version, backup);
                    SaveResult(state, taskId);
                    File.Delete(handoff);
                    restart = true;
                    if (ownsStage && stage != null) TryCleanup(runtime, stage, root);
                    if (ownsBackup && backup != null) TryCleanup(runtime, backup, root);
                }
                catch (Exception journalError) { runtime.Log("无法记录更新失败状态", journalError); }
            }
        }
        updateGate.Dispose();
        if (restart)
        {
            try
            {
                using var launcher = Process.Start(new ProcessStartInfo(SafePath(root, "ToolHelper_Web.exe"))
                    { UseShellExecute = false, WorkingDirectory = root, ArgumentList = { "--show-update" } });
            }
            catch (Exception error) { runtime.Log("无法重新打开工作台", error); }
        }
        if (!restart)
            MessageBox.Show($"更新未完成。请保留安装目录和备份，查看启动器日志后再恢复。\n{runtime.LauncherLog}",
                "ToolHelper_Web 更新", MessageBoxButtons.OK, MessageBoxIcon.Warning);
        return committed ? 0 : restart ? 2 : 1;
    }

    internal static void CheckTargets(string root, List<string> oldFiles, List<string> newFiles)
    {
        foreach (string file in oldFiles)
            if (!File.Exists(SafePath(root, file))) throw new IOException("旧版本受管文件缺失。");
        var previous = oldFiles.ToHashSet(StringComparer.OrdinalIgnoreCase);
        foreach (string file in newFiles)
        {
            string target = SafePath(root, file);
            if (!previous.Contains(file) && Exists(target)) throw new IOException("新文件与当前未受管文件或目录冲突。");
            for (string? parent = Path.GetDirectoryName(target); parent != null && !root.Equals(parent, StringComparison.OrdinalIgnoreCase);
                parent = Path.GetDirectoryName(parent))
            {
                if (File.Exists(parent)) throw new IOException("新文件的父级目录被文件占用。");
            }
        }
    }

    internal static void ReplaceFiles(string root, string stage, List<string> oldFiles, List<string> newFiles, List<string> changes)
    {
        foreach (string file in newFiles)
        {
            ReplaceFile(SafePath(stage, file), SafePath(root, file));
            changes.Add(file);
        }
        foreach (string file in oldFiles.Except(newFiles, StringComparer.OrdinalIgnoreCase))
        {
            File.Delete(SafePath(root, file));
            changes.Add(file);
        }
    }

    internal static void RestoreFiles(string root, string backup, List<string> oldFiles, List<string> changes)
    {
        var previous = oldFiles.ToHashSet(StringComparer.OrdinalIgnoreCase);
        foreach (string file in changes.AsEnumerable().Reverse())
        {
            if (previous.Contains(file)) ReplaceFile(SafePath(backup, file), SafePath(root, file));
            else File.Delete(SafePath(root, file));
        }
    }

    private static bool WaitForHealth(ManagedRuntime runtime, Process service, string version)
    {
        var elapsed = Stopwatch.StartNew();
        while (elapsed.Elapsed < TimeSpan.FromSeconds(45) && !service.HasExited)
        {
            if (runtime.IsReadyAsync(service.Id, version).GetAwaiter().GetResult()) return !service.HasExited;
            Thread.Sleep(500);
        }
        return false;
    }

    private static bool Exists(string path) => File.Exists(path) || Directory.Exists(path);

    internal static List<string> ExtractPackage(Stream zip, string stage, string version)
    {
        Directory.CreateDirectory(stage);
        var listed = new HashSet<string>(StringComparer.Ordinal);
        var explicitEntries = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var spellings = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        byte[] buffer = new byte[128 * 1024];
        long expanded = 0;
        int count = 0;
        using var archive = new ZipArchive(zip, ZipArchiveMode.Read, leaveOpen: true);
        foreach (var entry in archive.Entries)
        {
            if (++count > 30000) throw new IOException("ZIP 条目数量超限。");
            string name = entry.FullName;
            bool directory = name.EndsWith('/');
            if (directory) name = name[..^1];
            if (!explicitEntries.Add(name) || (entry.ExternalAttributes >> 16 & 0xF000) == 0xA000
                || (entry.ExternalAttributes & 0x400) != 0) throw new IOException("ZIP 含重复条目或链接。");
            if (directory && name == "ToolHelper_Web") continue;
            const string prefix = "ToolHelper_Web/";
            if (!name.StartsWith(prefix, StringComparison.Ordinal)) throw new IOException("ZIP 根目录无效。");
            string relative = name[prefix.Length..];
            string target = SafePath(stage, relative);
            for (int end = relative.Length; end > 0; end = relative.LastIndexOf('/', end - 1))
            {
                string segmentPath = relative[..end];
                if (!spellings.TryAdd(segmentPath, segmentPath) && spellings[segmentPath] != segmentPath)
                    throw new IOException("ZIP 路径大小写冲突。");
            }
            if (directory) { Directory.CreateDirectory(target); continue; }
            listed.Add(relative);
            if(entry.Length>(1L<<30) || (entry.Length>(1L<<20) && (entry.CompressedLength<=0 || entry.Length/Math.Max(1,entry.CompressedLength)>1000))) throw new IOException("ZIP 单文件或压缩比超限。");
            Directory.CreateDirectory(Path.GetDirectoryName(target)!);
            using var input=entry.Open(); using var output=new FileStream(target,FileMode.CreateNew,FileAccess.Write,FileShare.None);
            long written=0; int read;
            while((read=input.Read(buffer,0,buffer.Length))>0) { written+=read; expanded+=read; if(written>(1L<<30)||expanded>(4L<<30)) throw new IOException("ZIP 实际解包容量超限。"); output.Write(buffer,0,read); }
            if(written!=entry.Length) throw new IOException("ZIP 条目长度声明不一致。");
        }
        var files=ReadManagedFiles(Path.Combine(stage,"install-manifest.json"), version);
        if(!listed.SetEquals(files)) throw new IOException("ZIP 内容与包内受管文件清单不一致。");
        if(File.ReadAllText(Path.Combine(stage,"VERSION")).Trim()!=version || !File.Exists(Path.Combine(stage,$"app/toolhelper-local-service-{version}.jar")) || !File.Exists(Path.Combine(stage,"runtime/jre/bin/javaw.exe")) || !File.Exists(Path.Combine(stage,"ToolHelper_Web.exe"))) throw new IOException("ZIP 内版本或启动文件不匹配。");
        return files;
    }

    private static List<string> ReadManagedFiles(string manifest, string version)
    {
        using var doc = ReadJson(manifest);
        if (doc.RootElement.GetProperty("schemaVersion").GetInt32() != 1 || !doc.RootElement.TryGetProperty("files", out var files) || files.ValueKind != JsonValueKind.Array) throw new IOException("安装清单结构无效。");
        var result = new List<string>(); var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var item in files.EnumerateArray())
        {
            if (item.ValueKind != JsonValueKind.String) throw new IOException("安装清单文件名无效。");
            string name = item.GetString() ?? "";
            ValidateRelativePath(name);
            if (!seen.Add(name) || result.Count >= 30000) throw new IOException("安装清单包含重复项或条目超限。");
            result.Add(name);
        }
        if (!new[] { "VERSION", "install-manifest.json", "ToolHelper_Web.exe", "uninstall.exe", "runtime/jre/bin/javaw.exe", $"app/toolhelper-local-service-{version}.jar" }.All(seen.Contains)) throw new IOException("安装清单不完整。");
        return result;
    }

    private static void ValidateRelativePath(string relative)
    {
        if (relative.Length > 220 || relative.Contains('\\') || relative.StartsWith('/') || relative.Split('/').Length > 24
            || relative.Split('/').Any(part => string.IsNullOrWhiteSpace(part) || part is "." or ".."
                || part.EndsWith('.') || part.EndsWith(' ') || part.IndexOfAny(Path.GetInvalidFileNameChars()) >= 0
                || Regex.IsMatch(part.Split('.')[0], @"\A(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])\z", RegexOptions.IgnoreCase)))
            throw new IOException("安装包或清单含有不安全路径。");
    }

    private static string SafePath(string root, string relative)
    {
        ValidateRelativePath(relative);
        string fullRoot = Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
        string full = Path.GetFullPath(Path.Combine(root, relative.Replace('/', Path.DirectorySeparatorChar)));
        if (!full.StartsWith(fullRoot, StringComparison.OrdinalIgnoreCase)) throw new IOException("路径超出受控目录。");
        ManagedRuntime.ValidateNoReparsePath(full);
        return full;
    }
    private static void CopyFile(string source, string destination) { Directory.CreateDirectory(Path.GetDirectoryName(destination)!); File.Copy(source, destination); }
    private static void ReplaceFile(string source, string destination)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(destination)!);
        ManagedRuntime.ValidateNoReparsePath(Path.GetDirectoryName(destination)!);
        string temp = Path.Combine(Path.GetDirectoryName(destination)!, $".toolhelper-update-file-{Guid.NewGuid():N}");
        try { File.Copy(source, temp); File.Move(temp, destination, true); }
        catch { File.Delete(temp); throw; }
    }
    private static JsonDocument ReadJson(string path)
    {
        ManagedRuntime.ValidateNoReparsePath(path);
        if (new FileInfo(path).Length > 4 * 1024 * 1024) throw new IOException("更新元数据超限。");
        return JsonDocument.Parse(File.ReadAllText(path));
    }

    private static void SaveResult(string state, string taskId)
    {
        var path = Path.Combine(state, $"app-update-result-{taskId}.json");
        ManagedRuntime.ValidateNoReparsePath(path);
        File.Copy(Path.Combine(state, JournalName), path);
    }

    private static void WriteJournal(string state, string taskId, string phase, string root, string oldVersion, string newVersion, string? backup)
    {
        string path = Path.Combine(state, JournalName), temporary = path + "." + Guid.NewGuid().ToString("N");
        ManagedRuntime.ValidateNoReparsePath(path);
        using (var stream = new FileStream(temporary, FileMode.CreateNew))
        {
            JsonSerializer.Serialize(stream, new { schemaVersion = 1, taskId, phase, installRoot = root, oldVersion, newVersion, backup, updatedAt = DateTimeOffset.UtcNow });
            stream.Flush(flushToDisk: true);
        }
        File.Move(temporary, path, overwrite: true);
    }

    private static int Compare(string left, string right)
    {
        var stable = new Regex(@"\A(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\z");
        if (left.Length > 64 || right.Length > 64 || !stable.IsMatch(left) || !stable.IsMatch(right))
            throw new IOException("安装版本格式无效。");
        var a = left.Split('.'); var b = right.Split('.');
        for (int i = 0; i < 3; i++)
        {
            int result = a[i].Length.CompareTo(b[i].Length);
            if (result == 0) result = string.CompareOrdinal(a[i], b[i]);
            if (result != 0) return result;
        }
        return 0;
    }

    // 仅回收同一安装目录下、有成功事务记录的旧备份，保留当前回滚副本。
    private static void PruneBackups(ManagedRuntime runtime, string state, string root, string currentTask)
    {
        try
        {
            foreach (string path in Directory.EnumerateDirectories(root, ".toolhelper-update-backup-*", SearchOption.TopDirectoryOnly))
            {
                const string prefix = ".toolhelper-update-backup-";
                string name = Path.GetFileName(path);
                if (!name.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) continue;
                string task = name[prefix.Length..];
                if (task.Equals(currentTask, StringComparison.OrdinalIgnoreCase) || !Guid.TryParseExact(task, "D", out _)) continue;
                string resultPath = Path.Combine(state, $"app-update-result-{task}.json");
                if (!File.Exists(resultPath)) continue;
                using var result = ReadJson(resultPath);
                var data = result.RootElement;
                if (data.GetProperty("schemaVersion").GetInt32() == 1 && data.GetProperty("phase").GetString() == "COMMITTED"
                    && data.GetProperty("taskId").GetString() == task
                    && root.Equals(data.GetProperty("installRoot").GetString(), StringComparison.OrdinalIgnoreCase)
                    && path.Equals(data.GetProperty("backup").GetString(), StringComparison.OrdinalIgnoreCase)) TryCleanup(runtime, path, root);
            }
        }
        catch (Exception error) { runtime.Log("旧更新备份清理失败", error); }
    }

    private static void TryCleanup(ManagedRuntime runtime, string path, string parent)
    {
        try
        {
            if (!Directory.Exists(path) || !string.Equals(Path.GetDirectoryName(path), parent, StringComparison.OrdinalIgnoreCase)) return;
            var remaining = new Stack<string>(); remaining.Push(path);
            while (remaining.TryPop(out var directory))
            {
                ManagedRuntime.ValidateNoReparsePath(directory);
                foreach (string child in Directory.EnumerateFileSystemEntries(directory))
                {
                    ManagedRuntime.ValidateNoReparsePath(child);
                    if (Directory.Exists(child)) remaining.Push(child);
                }
            }
            Directory.Delete(path, recursive: true);
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException) { runtime.Log("更新暂存清理失败", error); }
    }
}
