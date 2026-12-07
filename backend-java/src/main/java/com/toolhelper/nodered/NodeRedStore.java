package com.toolhelper.nodered;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.LocalDataRoot;
import com.toolhelper.plugin.electerm.ArchiveExtractor;
import com.toolhelper.support.*;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.slf4j.*;

/** 程序切换与userDir分离；完整数据快照绝不作为日常保存入口。 */
@Component
public class NodeRedStore {
    private static final Logger LOG = LoggerFactory.getLogger(NodeRedStore.class);
    public record Release(int schemaVersion, String buildId, String platform, String nodeVersion,
            String nodeRedVersion, String fileName, long size, String sha256) {}
    public record Installation(String revision, Release release, List<String> files) {}
    public record Transaction(String operation, String revision, String backup, boolean hadCurrent) {}
    private final Path root, artifactRoot;
    private final ToolHelperProperties limits;
    private final JsonFiles json;
    private final ArchiveExtractor archives;
    private volatile boolean recoveryRequired;

    public NodeRedStore(LocalDataRoot dataRoot, ToolHelperProperties limits, JsonFiles json, ArchiveExtractor archives,
            @Value("${toolhelper.nodered.artifact-root:.runtime/nodered-artifacts}") String artifacts) throws IOException {
        this.root = dataRoot.root(); this.limits = limits; this.json = json; this.archives = archives;
        artifactRoot = Path.of(artifacts).toAbsolutePath().normalize();
        for (Path path : List.of(pluginRoot(), dataRoot(), backups(), pluginRoot().resolve("staging"))) SecurePaths.createDirectories(path);
        recover();
    }
    public Path pluginRoot() { return root.resolve("plugins/nodered"); }
    public Path current() { return pluginRoot().resolve("current"); }
    public Path dataRoot() { return root.resolve("nodered"); }
    public Path userDir() { return dataRoot().resolve("user-data"); }
    public Path managed() { return dataRoot().resolve("managed"); }
    public Path backups() { return pluginRoot().resolve("backup"); }
    public Path processRecord() { return dataRoot().resolve("process.json"); }
    public Path executable() { return current().resolve("app/node/node.exe"); }
    public Path host() { return current().resolve("app/host/server.cjs"); }
    private Path journal() { return pluginRoot().resolve("transaction.json"); }
    public boolean recoveryRequired() { return recoveryRequired; }

    public Release release() throws IOException {
        Path catalog = artifactRoot.resolve("release.json");
        if (!Files.exists(catalog, LinkOption.NOFOLLOW_LINKS)) throw new ApiException(409, "NODERED_BUILD_REQUIRED",
                "尚无已缓存的 Node-RED 组件清单；请检查 npm 官方源与网络连接");
        Release release = json.read(catalog, Release.class);
        validateRelease(release);
        return release;
    }
    public void validateRelease(Release release) {
        if (release == null || release.schemaVersion() != 1 || !"win-x64".equals(release.platform())
                || release.buildId() == null || !release.buildId().matches("[a-f0-9]{16,64}")
                || release.sha256() == null || !release.sha256().matches("[a-f0-9]{64}")
                || release.fileName() == null || !release.fileName().matches("toolhelper-nodered-[a-f0-9]{16,64}-win-x64\\.zip")
                || release.size() <= 0 || release.size() > limits.maxDownloadBytes()) {
            throw new ApiException(422, "NODERED_CATALOG_INVALID", "独立组件清单格式或大小不合法");
        }
    }
    public void writeRemoteCatalog(Release release) throws IOException {
        validateRelease(release);
        json.write(artifactRoot.resolve("release.json"), release);
    }
    public Path archivePath(String fileName) {
        if (fileName == null || !fileName.matches("toolhelper-nodered-[a-f0-9]{16,64}-win-x64\\.zip"))
            throw new ApiException(422, "NODERED_CATALOG_INVALID", "独立组件文件名不合法");
        return artifactRoot.resolve(fileName).normalize();
    }
    public Installation installed() throws IOException {
        if (!Files.exists(current(), LinkOption.NOFOLLOW_LINKS)) return null;
        SecurePaths.checkAncestors(current());
        Installation installation = json.read(current().resolve("install.json"), Installation.class);
        UUID.fromString(installation.revision());
        if (installation.files() == null || installation.files().isEmpty() || installation.files().size() > limits.maxArchiveEntries())
            throw new IOException("安装清单无效");
        if (installation.release() == null || installation.release().buildId() == null
                || !installation.release().buildId().matches("[a-f0-9]{16,64}")) throw new IOException("安装版本无效");
        Set<String> unique = new HashSet<>();
        for (String file : installation.files()) {
            SecurePaths.archivePath(current(), file, limits.maxPathDepth());
            if (!unique.add(file.toLowerCase(Locale.ROOT))) throw new IOException("重复安装条目");
        }
        if (!Files.isRegularFile(executable(), LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(host(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("宿主或Node缺失");
        return installation;
    }
    public void requireHealthy() {
        if (recoveryRequired) throw new ApiException(409, "NODERED_RECOVERY_REQUIRED", "组件事务需要核对，请查看项目下transaction.json及备份；不会自动覆盖数据");
    }
    public boolean hasFlows() throws IOException {
        Path flows = userDir().resolve("flows.json");
        if (!Files.exists(flows)) return false;
        SecurePaths.checkAncestors(flows);
        List<?> value = json.read(flows, List.class);
        return !value.isEmpty();
    }
    public synchronized Installation install(Release release, String taskId, boolean update) throws Exception {
        requireHealthy();
        Installation old = installed();
        if (!update && old != null) return old;
        Path asset = archivePath(release.fileName()); SecurePaths.checkAncestors(asset);
        if (Files.size(asset) != release.size() || !SecurePaths.sha256(asset).equals(release.sha256()))
            throw new ApiException(422, "NODERED_CHECKSUM_MISMATCH", "独立运行组件大小或SHA-256不符，原安装未改变");
        Path stage = pluginRoot().resolve("staging").resolve(UUID.fromString(taskId).toString());
        if (Files.exists(stage)) throw new IOException("候选目录已存在");
        List<String> files = archives.extract(asset, release.fileName(), stage);
        for (String needed : List.of("app/node/node.exe", "app/host/server.cjs", "app/host/security.cjs", "app/host/package-lock.json",
                "app/host/node_modules/node-red/package.json", "app/host/public/bridge.js")) {
            if (!files.contains(needed)) throw new ApiException(422, "NODERED_LAYOUT_INVALID", "独立运行组件缺少必要文件");
        }
        String revision = UUID.randomUUID().toString();
        Installation next = new Installation(revision, release, files);
        json.write(stage.resolve("install.json"), next);
        if (old != null) { verifyOwned(current(), old); snapshot(taskId); }
        switchInstallation(stage, next, old != null, taskId);
        return next;
    }
    private void switchInstallation(Path stage, Installation next, boolean hadCurrent, String id) throws IOException {
        Path backup = backups().resolve(UUID.fromString(id).toString());
        json.write(journal(), new Transaction("INSTALL", next.revision(), id, hadCurrent));
        try {
            if (hadCurrent) Files.move(current(), backup, StandardCopyOption.ATOMIC_MOVE);
            Files.move(stage, current(), StandardCopyOption.ATOMIC_MOVE);
            Files.delete(journal());
        } catch (IOException failure) {
            try {
                if (Files.exists(current()) && installed().revision().equals(next.revision())) {
                    Path failed = pluginRoot().resolve("staging").resolve("failed-" + UUID.randomUUID());
                    Files.move(current(), failed, StandardCopyOption.ATOMIC_MOVE);
                }
                if (!Files.exists(current()) && Files.exists(backup)) Files.move(backup, current(), StandardCopyOption.ATOMIC_MOVE);
                Files.deleteIfExists(journal());
            } catch (IOException recovery) { recoveryRequired = true; failure.addSuppressed(recovery); }
            throw failure;
        }
    }
    public synchronized void remove(String taskId) throws IOException {
        requireHealthy();
        Installation old = installed(); if (old == null) return;
        verifyOwned(current(), old);
        // 先快照并移出受管入口；失败与中断不会删除userDir或解密材料。
        snapshot(taskId);
        Path backup = backups().resolve(UUID.fromString(taskId).toString());
        json.write(journal(), new Transaction("REMOVE", old.revision(), taskId, true));
        Files.move(current(), backup, StandardCopyOption.ATOMIC_MOVE);
        Files.delete(journal());
        SecurePaths.deleteTree(pluginRoot(), backup);
    }
    private void recover() throws IOException {
        if (!Files.exists(journal(), LinkOption.NOFOLLOW_LINKS)) return;
        try {
            Transaction tx = json.read(journal(), Transaction.class);
            UUID.fromString(tx.revision());
            Path backup = backups().resolve(UUID.fromString(tx.backup()).toString());
            if (!Set.of("INSTALL", "REMOVE").contains(tx.operation())) throw new IOException("未知组件事务");
            if (!Files.exists(current()) && tx.hadCurrent()) {
                if (!Files.exists(backup)) throw new IOException("事务备份缺失");
                // 中断的删除只保留备份；中断的安装恢复原程序，绝不恢复覆盖真实userDir。
                if (tx.operation().equals("INSTALL")) Files.move(backup, current(), StandardCopyOption.ATOMIC_MOVE);
            }
            if (Files.exists(current())) installed();
            Files.delete(journal());
        } catch (Exception failure) {
            recoveryRequired = true;
            LOG.error("Node-RED组件恢复失败，停止后续修改 journal={}", journal(), failure);
        }
    }
    public void verifyOwned(Path base, Installation installation) throws IOException {
        Set<String> files = new HashSet<>(installation.files()); files.add("install.json");
        Files.walkFileTree(base, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs) throws IOException {
                SecurePaths.checkNode(path); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                SecurePaths.checkNode(path);
                String relative = base.relativize(path).toString().replace('\\', '/');
                if (!files.contains(relative)) throw new ApiException(409, "NODERED_UNKNOWN_FILES", "安装目录存在未知文件，停止更新/移除以保留文件");
                return FileVisitResult.CONTINUE;
            }
        });
    }
    public void snapshot(String id) throws IOException {
        Path target = dataRoot().resolve("snapshots").resolve(UUID.fromString(id).toString());
        SecurePaths.createDirectories(target);
        long[] bytes = {0};
        for (Path source : List.of(userDir(), managed())) {
            if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) continue;
            Files.walkFileTree(source, new SimpleFileVisitor<>() {
                @Override public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attrs) throws IOException {
                    SecurePaths.checkNode(directory); SecurePaths.createDirectories(target.resolve(source.getFileName()).resolve(source.relativize(directory)));
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    SecurePaths.checkNode(file); bytes[0] += attrs.size();
                    if (bytes[0] > limits.maxUserDataBytes()) throw new IOException("完整数据快照超过配额");
                    Files.copy(file, target.resolve(source.getFileName()).resolve(source.relativize(file)), StandardCopyOption.COPY_ATTRIBUTES);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        Installation current = installed(); if (current != null) json.write(target.resolve("installation.json"), current);
    }
    public Map<String, String> secrets() throws IOException {
        SecurePaths.createDirectories(userDir()); SecurePaths.createDirectories(managed());
        Path file = managed().resolve("secrets.json");
        if (Files.exists(file)) {
            @SuppressWarnings("unchecked") Map<String, String> value = json.read(file, Map.class);
            if (!value.keySet().equals(Set.of("credentialSecret", "flowKey")) || value.values().stream().anyMatch(v -> v == null || !v.matches("[a-f0-9]{64}")))
                throw new IOException("持久凭据材料无效，禁止自动重建");
            return value;
        }
        if (Files.exists(userDir().resolve("flows_cred.json"))) throw new ApiException(409, "NODERED_CREDENTIAL_SECRET_MISSING", "已有凭据但解密材料缺失，禁止生成新密钥覆盖");
        Map<String, String> value = Map.of("credentialSecret", randomSecret(), "flowKey", randomSecret());
        json.write(file, value); return value;
    }
    public static String randomSecret() {
        byte[] value = new byte[32]; new java.security.SecureRandom().nextBytes(value); return HexFormat.of().formatHex(value);
    }
}
