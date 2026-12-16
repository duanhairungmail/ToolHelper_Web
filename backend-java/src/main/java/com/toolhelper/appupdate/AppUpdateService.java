package com.toolhelper.appupdate;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.OfficialDownloadClient;
import com.toolhelper.plugin.electerm.PluginModels.Asset;
import com.toolhelper.support.ApiException;
import com.toolhelper.support.SecurePaths;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import com.toolhelper.support.JsonFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.regex.Pattern;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** ToolHelper_Web Windows ZIP 更新流程。下载仅写入专属用户数据暂存区，不直接修改安装目录。 */
@Service
public class AppUpdateService {
    private static final Logger LOG = LoggerFactory.getLogger(AppUpdateService.class);
    private static final String REPOSITORY = "duanhairungmail/ToolHelper_Web";
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)");
    private final long maxPackageBytes;
    private static final Set<String> ACTIVE = Set.of("QUEUED", "DOWNLOADING", "VERIFYING", "EXTRACTING", "READY_TO_APPLY", "APPLYING", "RECOVERY_REQUIRED");
    private static final long MAX_EXPANDED_BYTES = 4L << 30;
    private static final int MAX_ENTRIES = 30000;
    private static final int MAX_TASK_RECORDS = 128;
    private final OfficialDownloadClient downloads;
    private final ToolHelperProperties properties;
    private final JsonMapper json;
    private final AppUpdateActivityGuard activityGuard;
    private final AppUpdateMaintenance maintenance;
    private final String currentVersion;
    private final String installRoot;
    private final String handoffRoot;
    private final String shutdownToken;
    private final JsonFiles jsonFiles;
    private final ConfigurableApplicationContext context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("app-update-", 0).factory());
    private final Map<String, Selection> selections = new ConcurrentHashMap<>();
    private final Map<String, UpdateTask> tasks = new ConcurrentHashMap<>();
    private final Map<String, String> idempotency = new ConcurrentHashMap<>();
    private volatile CachedRelease cache;

    public record Check(String currentVersion, String latestVersion, boolean updateAvailable, boolean installSupported,
            String publishedAt, String releaseName, String releaseNotes, long packageBytes, String selectionId,
            String message) {}
    public record DownloadRequest(String selectionId, Boolean confirmed) {}
    public record ApplyRequest(String taskId, Boolean confirmed) {}
    public record TaskView(String taskId, String version, String status, long downloadedBytes, long totalBytes,
            String errorCode, String message) {}
    record Selection(long releaseId, String version, String zipName, long size, String digest,
            String downloadUrl, String checksumUrl, long checksumSize, String checksumDigest, Instant expires) {}
    private record CachedRelease(JsonNode release, String etag, Instant loaded) {}
    private static final class UpdateTask {
        final String id, version, directory;
        final long total;
        volatile String status = "QUEUED", errorCode, message = "准备下载";
        volatile long downloaded;
        volatile boolean localHandoff;
        volatile Instant updatedAt=Instant.now();
        volatile String digest, applyKeyHash, selectionId;
        final String keyHash;
        UpdateTask(String id, String version, long total, String directory, String keyHash) { this.id=id; this.version=version; this.total=total; this.directory=directory; this.keyHash=keyHash; }
        TaskView view() { return new TaskView(id, version, status, downloaded, total, errorCode, message); }
    }

    public AppUpdateService(OfficialDownloadClient downloads, ToolHelperProperties properties, JsonMapper json, AppUpdateActivityGuard activityGuard, AppUpdateMaintenance maintenance,
            @Value("${toolhelper.app-version:0.0.0}") String currentVersion,
            @Value("${toolhelper.install-root:}") String installRoot,
            @Value("${toolhelper.update-state-root:}") String handoffRoot,
            @Value("${toolhelper.shutdown-token:}") String shutdownToken,
            @Value("${toolhelper.app-update.max-package-bytes:1073741824}") long maxPackageBytes, ConfigurableApplicationContext context) {
        if (maxPackageBytes <= 0 || maxPackageBytes > (1L << 30)) throw new IllegalArgumentException("应用更新包配额无效");
        this.maxPackageBytes=maxPackageBytes;
        this.downloads=downloads; this.properties=properties; this.json=json; this.activityGuard=activityGuard; this.maintenance=maintenance; this.currentVersion=currentVersion;
        this.installRoot=installRoot; this.handoffRoot=handoffRoot; this.context=context; this.shutdownToken=shutdownToken; this.jsonFiles=new JsonFiles(json);
    }

    public String currentVersion() { return currentVersion; }

    public synchronized Check check() throws IOException, InterruptedException {
        requireValidVersion(currentVersion);
        JsonNode release = latest();
        Selection selection = select(release);
        selections.entrySet().removeIf(entry -> entry.getValue().expires().isBefore(Instant.now()));
        String id = UUID.randomUUID().toString();
        if (selections.size() >= 128) selections.clear();
        selections.put(id, selection);
        int order = compareVersions(selection.version(), currentVersion);
        boolean supported = supportedInstall();
        return new Check(currentVersion, selection.version(), order > 0, supported,
                release.path("published_at").asString(""), limit(release.path("name").asString(""), 200),
                limit(release.path("body").asString(""), 12000), selection.size(), id,
                order < 0 ? "远端版本低于当前版本，已禁止降级" : order == 0 ? "当前已是最新正式版" : supported ? "发现可用更新" : "当前安装形态不支持自动更新，请使用官方完整 ZIP 手动更新");
    }

    public synchronized TaskView download(DownloadRequest request, String key) {
        if (request == null || !Boolean.TRUE.equals(request.confirmed()) || request.selectionId() == null)
            throw new ApiException(400, "UPDATE_CONFIRMATION_REQUIRED", "需要明确确认下载更新包");
        if (key == null || !key.matches("[A-Za-z0-9_-]{16,128}")) throw new ApiException(400, "IDEMPOTENCY_KEY_REQUIRED", "需要合法的 Idempotency-Key");
        if (!supportedInstall()) throw new ApiException(409, "UPDATE_INSTALL_UNSUPPORTED", "当前安装形态不支持自动更新");
        String keyHash = hashKey(key);
        String oldTask = idempotency.get(keyHash);
        if (oldTask != null) {
            if (!request.selectionId().equals(tasks.get(oldTask).selectionId))
                throw new ApiException(409,"IDEMPOTENCY_CONFLICT","相同幂等键不能用于不同更新请求");
            return task(oldTask);
        }
        Selection selection = selections.get(request.selectionId());
        if (selection == null || selection.expires().isBefore(Instant.now())) throw new ApiException(409,"UPDATE_SELECTION_EXPIRED","版本选择已过期，请重新检查");
        if (compareVersions(selection.version(),currentVersion)<=0) throw new ApiException(409,"UPDATE_NOT_NEWER","仅允许安装高于当前版本的更新");
        pruneHistory();
        if (tasks.size() >= MAX_TASK_RECORDS) throw new ApiException(409,"UPDATE_RECORD_LIMIT","更新记录达到上限，请检查本机更新目录");
        if (tasks.values().stream().anyMatch(t -> ACTIVE.contains(task(t.id).status())))
            throw new ApiException(409, "APP_UPDATE_BUSY", "已有应用更新任务，请先完成或核对该任务");
        String id = UUID.randomUUID().toString();
        Path root = updateRoot().resolve(id).normalize();
        if (!root.startsWith(updateRoot())) throw new ApiException(500, "UPDATE_PATH_INVALID", "更新暂存路径无效");
        UpdateTask task = new UpdateTask(id, selection.version(), selection.size(), root.toString(), keyHash);
        task.selectionId=request.selectionId();
        tasks.put(id, task); idempotency.put(keyHash, id);
        try { SecurePaths.createDirectories(updateRoot()); Files.createDirectory(root); persistTask(task); } catch(IOException | IllegalStateException failure) { tasks.remove(id); idempotency.remove(keyHash); throw new ApiException(500,"UPDATE_STATE_WRITE_FAILED","无法安全记录更新任务，未开始下载"); }
        worker.submit(() -> runDownload(task, selection));
        return task.view();
    }

    public synchronized TaskView latestTask() {
        var ordered = tasks.values().stream().sorted(Comparator.comparing((UpdateTask t) -> t.updatedAt).reversed()).map(t -> task(t.id)).toList();
        return ordered.stream().filter(t -> ACTIVE.contains(t.status())).findFirst().orElse(ordered.isEmpty() ? null : ordered.getFirst());
    }

    public synchronized TaskView task(String id) {
        if (id == null || !id.matches("[0-9a-fA-F-]{36}")) throw new ApiException(404, "UPDATE_TASK_NOT_FOUND", "更新任务不存在");
        UpdateTask task = tasks.get(id);
        if (task == null) task = loadTask(id);
        if (task == null) throw new ApiException(404,"UPDATE_TASK_NOT_FOUND","更新任务不存在或已过期");
        tasks.putIfAbsent(id, task);
        expireStaged(task);
        if ("APPLYING".equals(task.status) && !task.localHandoff) return transactionResult(id, task.version);
        if (!task.keyHash.isBlank()) idempotency.putIfAbsent(task.keyHash, id);
        return task.view();
    }
    /** Apply 只建立受限 handoff；替换必须由启动器的外部 helper 执行。 */
    public synchronized TaskView apply(ApplyRequest request, String key) {
        if (request == null || !Boolean.TRUE.equals(request.confirmed()) || request.taskId() == null)
            throw new ApiException(400, "UPDATE_CONFIRMATION_REQUIRED", "应用更新需要再次明确确认");
        UpdateTask task = tasks.get(request.taskId());
        if (task != null) expireStaged(task);
        if (task != null && "APPLYING".equals(task.status) && Objects.equals(task.applyKeyHash, hashKey(key))) return task(task.id);
        if (task == null || !"READY_TO_APPLY".equals(task.status) || compareVersions(task.version, currentVersion) <= 0) throw new ApiException(409, "UPDATE_NOT_READY", "更新包尚未完成校验或任务结果待核对");
        if (!supportedInstall()) throw new ApiException(409, "UPDATE_INSTALL_UNSUPPORTED", "无法验证 Windows x64 ZIP 安装身份或写入权限；请手动升级");
        preflightInstall(task);
        if (!task.version.matches("[0-9]+\\.[0-9]+\\.[0-9]+") || task.digest == null || !task.digest.matches("[0-9a-f]{64}")) throw new ApiException(409,"UPDATE_HANDOFF_INVALID","更新任务缺少完整校验信息");
        if (handoffRoot == null || handoffRoot.isBlank()) throw new ApiException(409,"UPDATE_HELPER_UNAVAILABLE","启动器未提供更新交接目录，请手动升级");
        if (!maintenance.begin()) throw new ApiException(409,"APP_UPDATE_BUSY","仍有请求正在执行，请稍后再应用更新",true);
        try {
            activityGuard.requireIdle();
            return handoff(task, key);
        } finally { maintenance.end(); }
    }

    private TaskView handoff(UpdateTask task, String key) {
        task.localHandoff=true;
        task.status="APPLYING";
        task.applyKeyHash=hashKey(key);
        task.message="正在交接更新";
        try {
            Path state=Path.of(handoffRoot).toAbsolutePath().normalize(); SecurePaths.createDirectories(state);
            persistTask(task);
            Path handoff = state.resolve("app-update-handoff.json");
            Path pending = state.resolve(".app-update-handoff-" + UUID.randomUUID());
            var data=Map.of("schemaVersion",1,"taskId",task.id,"version",task.version,"sha256",task.digest,"installRoot",Path.of(installRoot).toAbsolutePath().normalize().toString(),"createdAt",Instant.now().toString(),
                    "servicePid",ProcessHandle.current().pid(),"serviceProof",SecurePaths.hash(shutdownToken),"oldVersion",currentVersion);
            SecurePaths.checkAncestors(handoff);
            if (Files.exists(handoff, LinkOption.NOFOLLOW_LINKS)) throw new IOException("存在未完成的交接");
            boolean created = false, moved = false;
            try {
                try (var channel = java.nio.channels.FileChannel.open(pending, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    created = true;
                    var buffer = java.nio.ByteBuffer.wrap(json.writeValueAsBytes(data));
                    while (buffer.hasRemaining()) channel.write(buffer);
                    channel.force(true);
                }
                Files.move(pending, handoff, StandardCopyOption.ATOMIC_MOVE);
                moved = true;
            } finally {
                if (created && !moved) Files.deleteIfExists(pending);
            }
            maintenance.commit();
            Thread closer=new Thread(() -> { try { Thread.sleep(250); } catch(InterruptedException e){Thread.currentThread().interrupt();} context.close(); },"toolhelper-update-shutdown"); closer.setDaemon(false); closer.start();
            task.message="已交由本机启动器执行，等待服务重启核验"; return task.view();
        } catch(Exception error) {
            task.localHandoff=false;
            task.status="READY_TO_APPLY";
            task.message="更新包已暂存";
            try { persistTask(task); } catch (RuntimeException failure) { LOG.warn("无法恢复更新任务记录 task={}",task.id); }
            LOG.warn("无法建立更新交接 task={} type={}",task.id,error.getClass().getSimpleName());
            throw new ApiException(500,"UPDATE_HANDOFF_FAILED","无法建立安全更新交接，当前安装未更改");
        }
    }

    private void runDownload(UpdateTask task, Selection selection) {
        Path root = Path.of(task.directory).toAbsolutePath().normalize();
        try {
            SecurePaths.checkAncestors(root);
            if (!root.startsWith(updateRoot())) throw new IOException("更新暂存目录不安全");
            if (Files.getFileStore(root).getUsableSpace() < selection.size() + MAX_EXPANDED_BYTES + (64L << 20))
                throw new IOException("用户数据卷空间不足");
            task.status="DOWNLOADING"; task.message="正在下载并验证校验文件"; persistTask(task);
            String sidecar = readSidecar(selection);
            Asset asset = new Asset(selection.releaseId(), selection.version(), selection.releaseId(), selection.zipName(), selection.size(), sidecar, selection.downloadUrl());
            Path zip = root.resolve(selection.zipName());
            downloads.download(asset, zip, maxPackageBytes, (done, total) -> task.downloaded=done);
            task.status="VERIFYING"; task.message="正在检查 ZIP 结构"; persistTask(task);
            task.status="EXTRACTING"; persistTask(task);
            validateAndExtract(zip, root.resolve("package"), selection.version());
            task.digest=sidecar;
            task.status="READY_TO_APPLY"; task.message="安装包已校验并暂存，等待再次确认"; persistTask(task);
        } catch (Exception error) {
            LOG.warn("应用更新准备失败 task={} type={}", task.id, error.getClass().getSimpleName());
            task.status="FAILED"; task.errorCode=error instanceof ApiException api ? api.code() : "UPDATE_PREPARATION_FAILED";
            task.message=error instanceof ApiException ? error.getMessage() : "下载或暂存失败；当前安装未更改";
            try { persistTask(task); cleanupPayload(root); }
            catch (IOException | RuntimeException cleanup) { task.message += "；临时文件清理失败，需人工检查"; }
        }
    }

    @PostConstruct
    public void recoverTasks() {
        Path root=updateRoot();
        try {
            if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
            SecurePaths.checkAncestors(root);
            try(var children=Files.list(root)) {
                for(Path directory:children.filter(Files::isDirectory).toList()) {
                    String id=directory.getFileName().toString();
                    if(!id.matches("[0-9a-fA-F-]{36}")) continue;
                    UpdateTask task=loadTask(id); if(task==null) continue;
                    if(Set.of("QUEUED","DOWNLOADING","VERIFYING","EXTRACTING").contains(task.status)) {
                        task.status="INTERRUPTED"; task.errorCode="UPDATE_INTERRUPTED"; task.message="服务重启导致准备任务中断；不会自动继续下载或应用"; persistTask(task);
                        try { cleanupPayload(directory); } catch (RuntimeException | IOException error) { LOG.warn("无法清理中断任务的暂存文件 task={}",id); }
                    }
                    tasks.put(id,task); if(!task.keyHash.isBlank()) idempotency.put(task.keyHash,id);
                }
            }
        } catch(IOException error) { throw new IllegalStateException("无法安全恢复应用更新任务状态",error); }
    }

    private void expireStaged(UpdateTask task) {
        if (!"READY_TO_APPLY".equals(task.status) || (compareVersions(task.version, currentVersion) > 0
                && task.updatedAt.plus(Duration.ofDays(properties.taskRetentionDays())).isAfter(Instant.now()))) return;
        task.status = "INTERRUPTED";
        task.errorCode = "UPDATE_EXPIRED";
        task.message = "已暂存的更新过期或已不适用，请重新检查";
        try {
            persistTask(task);
            cleanupPayload(Path.of(task.directory));
        } catch (IOException | RuntimeException error) {
            LOG.warn("无法回收过期更新暂存 task={}", task.id, error);
        }
    }

    private void pruneHistory() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(properties.taskRetentionDays()));
        for (UpdateTask task : tasks.values()) {
            if (!task.updatedAt.isBefore(cutoff) || ACTIVE.contains(task(task.id).status())) continue;
            // expireStaged 可能刚写入过期回执，保留它供页面显示。
            if (!task.updatedAt.isBefore(cutoff)) continue;
            try {
                SecurePaths.deleteTree(updateRoot(), Path.of(task.directory));
                tasks.remove(task.id, task);
                idempotency.remove(task.keyHash, task.id);
            } catch (IOException | RuntimeException error) {
                LOG.warn("无法清理过期更新记录 task={}", task.id, error);
            }
        }
    }

    private UpdateTask loadTask(String id) {
        try {
            Path directory=updateRoot().resolve(id).normalize(); Path state=directory.resolve(".task.json");
            if(!directory.startsWith(updateRoot()) || !Files.isRegularFile(state) || Files.isSymbolicLink(directory) || Files.isSymbolicLink(state)) return null;
            JsonNode value=jsonFiles.read(state, JsonNode.class);
            if(!id.equals(value.path("taskId").asString()) || !VERSION.matcher(value.path("version").asString()).matches()) return null;
            UpdateTask task=new UpdateTask(id,value.path("version").asString(),value.path("totalBytes").asLong(),directory.toString(),value.path("keyHash").asString(""));
            task.selectionId=value.path("selectionId").asString("");
            task.updatedAt=Instant.parse(value.path("updatedAt").asString());
            task.applyKeyHash=value.path("applyKeyHash").asString("");
            task.status=value.path("status").asString("INTERRUPTED"); task.downloaded=value.path("downloadedBytes").asLong();
            task.errorCode=value.path("errorCode").isNull()?null:value.path("errorCode").asString();
            task.message=value.path("message").asString("更新状态已恢复"); task.digest=value.path("digest").isNull()?null:value.path("digest").asString();
            return task;
        } catch(Exception error) { return null; }
    }

    private void persistTask(UpdateTask task) {
        try {
            Path directory=Path.of(task.directory).toAbsolutePath().normalize();
            if(!directory.startsWith(updateRoot()) || Files.isSymbolicLink(directory)) throw new IOException("更新任务状态路径无效");
            SecurePaths.createDirectories(directory);
            Map<String,Object> data=new LinkedHashMap<>(); data.put("taskId",task.id); data.put("version",task.version); data.put("status",task.status);
            data.put("downloadedBytes",task.downloaded); data.put("totalBytes",task.total); data.put("errorCode",task.errorCode);
            data.put("message",task.message); data.put("digest",task.digest); data.put("keyHash",task.keyHash); data.put("applyKeyHash",task.applyKeyHash);
            data.put("selectionId",task.selectionId);
            task.updatedAt=Instant.now();
            data.put("updatedAt",task.updatedAt.toString());
            jsonFiles.write(directory.resolve(".task.json"), data);
        } catch(IOException failure) { throw new IllegalStateException("无法原子保存更新任务状态",failure); }
    }
    private TaskView transactionResult(String id, String fallbackVersion) {
        try {
            if(handoffRoot==null || handoffRoot.isBlank()) throw new IOException("state root unavailable");
            Path path=Path.of(handoffRoot).resolve("app-update-result-" + id + ".json");
            if(!Files.isRegularFile(path)) path=Path.of(handoffRoot).resolve("app-update-transaction.json");
            if(!Files.isRegularFile(path)) throw new IOException("transaction missing");
            JsonNode value=jsonFiles.read(path,JsonNode.class);
            if(value.path("schemaVersion").asInt()!=1 || !id.equals(value.path("taskId").asString()) || !Path.of(installRoot).toAbsolutePath().normalize().equals(Path.of(value.path("installRoot").asString())) ) throw new IOException("transaction mismatch");
            String phase=value.path("phase").asString(); String status=switch(phase) {
                case "COMMITTED" -> compareVersions(currentVersion,value.path("newVersion").asString()) >= 0 ? "SUCCEEDED" : "RECOVERY_REQUIRED"; case "ROLLED_BACK", "FAILED" -> "FAILED";
                default -> "RECOVERY_REQUIRED";
            };
            String message=switch(status) { case "SUCCEEDED" -> "新版本已通过健康检查并完成更新"; case "FAILED" -> phase.equals("ROLLED_BACK") ? "更新失败，已恢复旧版本文件" : "更新失败，旧版安装未切换"; case "RECOVERY_REQUIRED" -> "更新恢复状态待人工核对，请勿重复应用"; default -> "启动器正在执行更新事务"; };
            return new TaskView(id,value.path("newVersion").asString(),status,0,0,status.equals("FAILED") ? (phase.equals("ROLLED_BACK") ? "UPDATE_ROLLED_BACK" : "UPDATE_FAILED") : null,message);
        } catch(Exception error) { return new TaskView(id,fallbackVersion,"RECOVERY_REQUIRED",0,0,"UPDATE_RESULT_UNKNOWN","更新事务结果待核对，请查看启动器日志；不要重复应用"); }
    }
    private static String hashKey(String key) { return SecurePaths.hash(key); }
    private JsonNode latest() throws IOException, InterruptedException {
        CachedRelease found=cache;
        if (found == null || found.loaded().plusSeconds(300).isBefore(Instant.now())) {
            var response = downloads.conditionalMetadata(URI.create("https://api.github.com/repos/" + REPOSITORY + "/releases/latest"),
                    found == null ? "" : found.etag());
            JsonNode release = response.notModified() && found != null ? found.release() : json.readTree(response.body());
            if (!release.path("draft").isBoolean() || release.path("draft").asBoolean()
                    || !release.path("prerelease").isBoolean() || release.path("prerelease").asBoolean()) throw new ApiException(422,"RELEASE_UNSUPPORTED","仅支持正式 Release");
            cache = new CachedRelease(release, response.etag(), Instant.now());
            found = cache;
        }
        return found.release();
    }

    Selection select(JsonNode release) {
        String tag=release.path("tag_name").asString("");
        String version=tag.startsWith("v")?tag.substring(1):tag;
        requireValidVersion(version);
        String zipName="ToolHelper_Web_v"+version+".zip", sumName=zipName+".sha256";
        JsonNode zip=null, sum=null; int zips=0, sums=0;
        for (JsonNode asset:release.path("assets")) {
            if (zipName.equals(asset.path("name").asString())) { zip=asset; zips++; }
            if (sumName.equals(asset.path("name").asString())) { sum=asset; sums++; }
        }
        if (release.path("id").asLong()<=0 || zips!=1 || sums!=1) throw new ApiException(422,"UPDATE_ASSET_INVALID","Release 必须包含唯一匹配的 ZIP 和 SHA-256 文件");
        long size=zip.path("size").isIntegralNumber() ? zip.path("size").asLong(-1) : -1;
        if (size<1 || size>maxPackageBytes) throw new ApiException(422,"UPDATE_PACKAGE_TOO_LARGE","更新包大小不符合限制");
        if (!sum.path("size").isIntegralNumber() || sum.path("size").asLong()<1 || sum.path("size").asLong()>512)
            throw new ApiException(422,"CHECKSUM_INVALID","校验文件大小不符合限制");
        URI zipUri=assetUri(zip,tag,zipName), sumUri=assetUri(sum,tag,sumName);
        String apiDigest=digest(zip);
        return new Selection(release.path("id").asLong(),version,zipName,size,apiDigest,zipUri.toString(),sumUri.toString(),sum.path("size").asLong(),digest(sum),Instant.now().plusSeconds(900));
    }

    private static String digest(JsonNode asset) {
        JsonNode value = asset.path("digest");
        if (value.isMissingNode() || value.isNull()) return "";
        String digest = value.asString("");
        if (!digest.matches("sha256:[0-9a-fA-F]{64}"))
            throw new ApiException(422, "UPDATE_DIGEST_INVALID", "GitHub 资产摘要格式无效");
        return digest.substring(7).toLowerCase(Locale.ROOT);
    }

    private URI assetUri(JsonNode asset,String tag,String expectedName) {
        String value=asset.path("browser_download_url").asString(""); URI uri;
        try { uri=URI.create(value); } catch (IllegalArgumentException ex) { throw new ApiException(422,"UPDATE_ASSET_URL_INVALID","Release 资产地址无效"); }
        OfficialDownloadClient.validateUrl(uri);
        if (!"github.com".equals(uri.getHost()) || !("/"+REPOSITORY+"/releases/download/"+tag+"/"+expectedName).equals(uri.getRawPath()) || uri.getRawQuery()!=null || uri.getRawFragment()!=null)
            throw new ApiException(422,"UPDATE_ASSET_URL_UNTRUSTED","Release 资产来源不符合固定仓库规则");
        return uri;
    }

    private String readSidecar(Selection selection) throws IOException, InterruptedException {
        byte[] bytes=downloads.boundedBody(URI.create(selection.checksumUrl()),512,false);
        for (byte value : bytes) if (value < 0) throw new ApiException(422, "CHECKSUM_INVALID", "校验文件必须为 ASCII 文本");
        if (bytes.length != selection.checksumSize() || (!selection.checksumDigest().isEmpty()
                && !selection.checksumDigest().equals(SecurePaths.hash(new String(bytes, StandardCharsets.US_ASCII)))))
            throw new ApiException(422,"CHECKSUM_MISMATCH","校验文件与发布资产元数据不一致");
        return parseSidecar(bytes, selection.zipName(), selection.digest());
    }

    static String parseSidecar(byte[] bytes, String zipName, String expectedDigest) {
            String text=new String(bytes,StandardCharsets.US_ASCII).replaceFirst("\\r?\\n\\z", "");
            String expected=Pattern.quote(zipName);
            if (!text.matches("[0-9a-fA-F]{64}[ \t]+(?:\\*?"+expected+")")) throw new ApiException(422,"CHECKSUM_INVALID","校验文件格式或文件名不匹配");
            String hash=text.substring(0,64).toLowerCase(Locale.ROOT);
            if (!expectedDigest.isEmpty() && !expectedDigest.equals(hash)) throw new ApiException(422,"CHECKSUM_MISMATCH","Release API 摘要与校验文件不一致");
            return hash;
    }

    void validateAndExtract(Path archive, Path destination, String version) throws IOException {
        Files.createDirectory(destination);
        Set<String> paths = new HashSet<>(), files = new HashSet<>();
        Map<String, String> spellings = new HashMap<>(); long expanded=0; int count=0;
        try (ZipFile zip=ZipFile.builder().setPath(archive).get()) {
            Enumeration<ZipArchiveEntry> entries=zip.getEntries(); byte[] buffer=new byte[128*1024];
            while(entries.hasMoreElements()) {
                ZipArchiveEntry entry=entries.nextElement(); String raw=entry.getName();
                boolean directory=entry.isDirectory() || raw.endsWith("/");
                if(directory && raw.endsWith("/")) raw=raw.substring(0,raw.length()-1);
                if (++count>MAX_ENTRIES || raw.isBlank() || raw.startsWith("/") || raw.matches("^[A-Za-z]:.*") || entry.isUnixSymlink() || (entry.getExternalAttributes() & 0x400L) != 0) throw new IOException("ZIP 条目不安全");
                if (!paths.add(raw.toLowerCase(Locale.ROOT))) throw new IOException("ZIP 存在重复或大小写冲突路径");
                if(directory && raw.equals("ToolHelper_Web")) continue;
                String[] parts=raw.split("/",-1); if (parts.length<2 || !"ToolHelper_Web".equals(parts[0])) throw new IOException("ZIP 根目录无效");
                String relative = raw.substring("ToolHelper_Web/".length());
                Path target = manifestPath(destination, relative);
                // 隐式目录也参与检查，例如 app/a 与 APP/b。
                for (int end = relative.length(); end > 0; end = relative.lastIndexOf('/', end - 1)) {
                    String prefix = relative.substring(0, end);
                    String first = spellings.putIfAbsent(prefix.toLowerCase(Locale.ROOT), prefix);
                    if (first != null && !first.equals(prefix)) throw new IOException("ZIP 路径大小写冲突");
                }
                if(directory) { Files.createDirectories(target); continue; }
                if(entry.getSize()<0 || entry.getSize()>(1L<<30)) throw new IOException("ZIP 单文件容量超限");
                long compressed=entry.getCompressedSize(); if(entry.getSize()>(1L<<20) && (compressed<=0 || entry.getSize()/Math.max(1,compressed)>1000)) throw new IOException("ZIP 压缩比超限");
                Files.createDirectories(target.getParent()); long written=0;
                try(var in=zip.getInputStream(entry); var out=Files.newOutputStream(target,StandardOpenOption.CREATE_NEW)) {
                    int n; while((n=in.read(buffer))!=-1) { written+=n; expanded+=n; if(written>(1L<<30) || expanded>MAX_EXPANDED_BYTES) throw new IOException("ZIP 实际解包容量超限"); out.write(buffer,0,n); }
                }
                if(written!=entry.getSize()) throw new IOException("ZIP 条目长度声明与实际内容不符");
                files.add(relative);
            }
        }
        if (!new HashSet<>(readManifest(destination)).equals(files)) throw new IOException("ZIP 内容与安装清单不一致");
        if(!Files.readString(destination.resolve("VERSION")).trim().equals(version)
                || !Files.isRegularFile(destination.resolve("ToolHelper_Web.exe"))
                || !Files.isRegularFile(destination.resolve("uninstall.exe"))
                || !Files.isRegularFile(destination.resolve("runtime/jre/bin/javaw.exe"))
                || !Files.isRegularFile(destination.resolve("app/toolhelper-local-service-"+version+".jar"))) throw new IOException("ZIP 缺少必要文件或版本不匹配");
    }
    private static Path manifestPath(Path root, String relative) {
        if (relative.endsWith("/") || relative.matches("(?i)(?:.*/)?(?:COM|LPT)[¹²³](?:[./].*)?")) {
            throw SecurePaths.unsafe("安装清单或 ZIP 路径不安全");
        }
        return SecurePaths.archivePath(root, relative, 24);
    }

    private List<String> readManifest(Path root) throws IOException {
        Path manifest = root.resolve("install-manifest.json");
        SecurePaths.checkAncestors(manifest);
        if (!Files.isRegularFile(manifest) || Files.size(manifest) > 4L * 1024 * 1024) {
            throw new IOException("安装清单缺失或超限");
        }
        JsonNode data = jsonFiles.read(manifest, JsonNode.class);
        JsonNode declared = data.path("files");
        if (!data.path("schemaVersion").isIntegralNumber() || !data.path("schemaVersion").canConvertToInt()
                || data.path("schemaVersion").asInt() != 1 || !declared.isArray() || declared.size() > MAX_ENTRIES) {
            throw new IOException("安装清单结构无效");
        }
        List<String> files = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode item : declared) {
            if (!item.isString()) throw new IOException("安装清单文件名无效");
            String relative = item.asString();
            manifestPath(root, relative);
            if (!seen.add(relative.toLowerCase(Locale.ROOT))) throw new IOException("安装清单包含重复路径");
            files.add(relative);
        }
        return files;
    }

    /** 在 Java 停服前检查旧文件、目标冲突及事务峰值所需空间。 */
    private void preflightInstall(UpdateTask task) {
        try {
            Path root = Path.of(installRoot).toAbsolutePath().normalize();
            Path versionFile = root.resolve("VERSION");
            SecurePaths.checkAncestors(versionFile);
            if (!Files.readString(versionFile).trim().equals(currentVersion)) throw new IOException("安装版本发生变化");
            Path payload = Path.of(task.directory).resolve("package");
            SecurePaths.requireInside(updateRoot(), payload);
            long required = checkInstallTargets(root, payload);
            Path probe = root.resolve(".toolhelper-update-write-test-" + UUID.randomUUID());
            Files.write(probe, new byte[]{1}, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            Files.delete(probe);
            if (Files.getFileStore(root).getUsableSpace() < required) throw new IOException("安装磁盘空间不足");
            Path state = Path.of(handoffRoot);
            Path journal = state.resolve("app-update-transaction.json");
            SecurePaths.checkAncestors(journal);
            if (Files.exists(journal, LinkOption.NOFOLLOW_LINKS)
                    && !Set.of("COMMITTED", "ROLLED_BACK", "FAILED").contains(jsonFiles.read(journal, JsonNode.class).path("phase").asString())) {
                throw new IOException("之前的更新事务尚未确认完成");
            }
            if (Files.exists(state.resolve("app-update-handoff.json"), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("发现未完成的更新交接");
            }
        } catch (Exception error) {
            LOG.warn("应用更新预检失败 task={}", task.id, error);
            throw new ApiException(409, "UPDATE_PREFLIGHT_FAILED", "安装目录、受管文件、磁盘空间或恢复状态无法验证；请查看日志或手动升级");
        }
    }

    long checkInstallTargets(Path root, Path payload) throws IOException {
        Set<String> oldFiles = new HashSet<>();
        long backup = 0, incoming = 0;
        for (String file : readManifest(root)) {
            Path target = manifestPath(root, file);
            SecurePaths.checkAncestors(target);
            if (!Files.isRegularFile(target)) throw new IOException("当前受管文件缺失或类型异常");
            oldFiles.add(file.toLowerCase(Locale.ROOT));
            backup = Math.addExact(backup, Files.size(target));
        }
        if (!oldFiles.containsAll(Set.of("version", "install-manifest.json", "toolhelper_web.exe", "uninstall.exe",
                "runtime/jre/bin/javaw.exe", "app/toolhelper-local-service-" + currentVersion + ".jar"))) {
            throw new IOException("当前安装清单不完整");
        }
        for (String file : readManifest(payload)) {
            Path source = manifestPath(payload, file);
            SecurePaths.checkAncestors(source);
            if (!Files.isRegularFile(source)) throw new IOException("已解包受管文件缺失");
            incoming = Math.addExact(incoming, Files.size(source));
            Path target = manifestPath(root, file);
            SecurePaths.checkAncestors(target);
            if (!oldFiles.contains(file.toLowerCase(Locale.ROOT)) && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("新文件与未受管路径冲突");
            }
            for (Path parent = target.getParent(); !parent.equals(root); parent = parent.getParent()) {
                if (Files.exists(parent, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(parent)) {
                    throw new IOException("新文件的父级目录被文件占用");
                }
            }
        }
        // 安装卷同时保存旧版备份、解包目录和逐步写入的新文件。
        return Math.addExact(Math.addExact(backup, Math.multiplyExact(incoming, 2)), 64L << 20);
    }

    private boolean supportedInstall() {
        if(!System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("windows") || !System.getProperty("os.arch","").toLowerCase(Locale.ROOT).matches("amd64|x86_64")) return false;
        if(installRoot.isBlank() || handoffRoot.isBlank() || shutdownToken.isBlank() || !VERSION.matcher(currentVersion).matches()) return false;
        try {
            Path root = Path.of(installRoot).toAbsolutePath().normalize();
            Path manifest = root.resolve("install-manifest.json");
            SecurePaths.checkAncestors(manifest);
            JsonNode owner = jsonFiles.read(Path.of(handoffRoot).resolve("instance.json"), JsonNode.class);
            // 健康检查会早于托盘接管完成，防止新服务在无人观察退出时再次交接。
            long launcherPid = owner.path("LauncherPid").asLong();
            return owner.path("Pid").asLong() == ProcessHandle.current().pid() && launcherPid > 0
                    && ProcessHandle.of(launcherPid).filter(ProcessHandle::isAlive).isPresent()
                    && Files.isRegularFile(manifest) && Files.isWritable(root)
                    && jsonFiles.read(manifest, JsonNode.class).path("schemaVersion").asInt() == 1;
        }
        catch(Exception ignored) { return false; }
    }
    private Path updateRoot(){ return properties.root().resolve("app-update").toAbsolutePath().normalize(); }
    private void cleanupPayload(Path root) throws IOException { if(!root.startsWith(updateRoot()) || Files.isSymbolicLink(root)) throw new IOException("清理路径不安全"); try(var children=Files.list(root)){ for(Path path:children.filter(p->!p.getFileName().toString().equals(".task.json")).toList()) SecurePaths.deleteTree(root,path); } }
    private static String limit(String s,int n){return s.length()<=n?s:s.substring(0,n);}
    static void requireValidVersion(String value){if(value==null||value.length()>64||!VERSION.matcher(value).matches()) throw new ApiException(422,"VERSION_UNSUPPORTED","不支持的应用版本格式");}
    static int compareVersions(String a,String b){String[] aa=a.split("[-.]"),bb=b.split("[-.]");for(int i=0;i<3;i++){int c=new java.math.BigInteger(aa[i]).compareTo(new java.math.BigInteger(bb[i]));if(c!=0)return c;}return 0;}
    @PreDestroy public void close(){worker.shutdownNow();}
}
