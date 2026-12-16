package com.toolhelper.nodered;

import com.toolhelper.plugin.common.OfficialDownloadClient;
import com.toolhelper.support.ApiException;
import com.toolhelper.support.SecurePaths;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.nio.file.*;
import java.util.function.BiConsumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 查询 npm 官方 latest 标签，并在本机私有暂存区构建 Node-RED 便携运行环境。 */
@Component
public class NodeRedReleaseClient {
    private static final String NODE_VERSION = "22.23.5";
    private final OfficialDownloadClient downloads;
    private final NodeRedStore store;
    private final JsonMapper mapper;
    private final Path installer;
    private final Path cacheRoot;

    public NodeRedReleaseClient(OfficialDownloadClient downloads, NodeRedStore store, JsonMapper mapper,
            @Value("${toolhelper.nodered.installer:runtime-nodered/install-runtime.ps1}") String installer,
            @Value("${toolhelper.nodered.artifact-root:.runtime/nodered-artifacts}") String cacheRoot) {
        this.downloads = downloads; this.store = store; this.mapper = mapper;
        this.installer = Path.of(installer).toAbsolutePath().normalize();
        this.cacheRoot = Path.of(cacheRoot).toAbsolutePath().normalize();
    }

    /** 候选版本来自 npm 的 latest dist-tag，用户端不会提供版本号或 URL。 */
    public NodeRedStore.Release release() throws IOException, InterruptedException {
        JsonNode metadata = mapper.readTree(downloads.metadata(java.net.URI.create("https://registry.npmjs.org/node-red/latest")));
        return selectLatest(metadata);
    }

    static NodeRedStore.Release selectLatest(JsonNode metadata) {
        String version = metadata.path("version").asString("");
        if (!version.matches("(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)")) {
            throw new ApiException(502, "NODERED_VERSION_INVALID", "npm 官方源未返回有效的正式 Node-RED 版本", true);
        }
        String engines = metadata.path("engines").path("node").asString("");
        java.util.regex.Matcher majors = java.util.regex.Pattern.compile("(?:^|\\|\\|)\\s*(?:>=|>|=|\\^|~)?\\s*(\\d+)\\.").matcher(engines);
        boolean supported = false;
        while (majors.find()) {
            int major = Integer.parseInt(majors.group(1));
            if (major <= 22) supported = true;
        }
        if (engines.isBlank() || !supported) {
            throw new ApiException(422, "NODERED_NODE_VERSION_UNSUPPORTED", "最新版 Node-RED 与 ToolHelper 私有 Node.js 运行时不兼容");
        }
        String buildId = SecurePaths.hash("node-" + NODE_VERSION + ":node-red-" + version).substring(0, 24);
        return new NodeRedStore.Release(1, buildId, "win-x64", NODE_VERSION, version,
                "toolhelper-nodered-" + buildId + "-win-x64.zip", 1, "0".repeat(64));
    }

    /** 下载 Node.js 官方校验版并从 npm 安装精确版本；只在候选 ZIP 校验后由 Store 安装切换。 */
    public NodeRedStore.Release ensureArchive(NodeRedStore.Release candidate, BiConsumer<Long, Long> progress)
            throws IOException, InterruptedException {
        store.validateRelease(candidate);
        SecurePaths.createDirectories(cacheRoot);
        if (!Files.isRegularFile(installer, LinkOption.NOFOLLOW_LINKS)) throw new IOException("缺少随应用发布的 Node-RED 安装器");
        SecurePaths.checkAncestors(installer);
        Path target = store.archivePath(candidate.fileName());
        SecurePaths.checkAncestors(target);
        Files.deleteIfExists(target);
        Path log = cacheRoot.resolve("nodered-install-" + java.util.UUID.randomUUID() + ".log");
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                "-File", installer.toString(), "-NodeRedVersion", candidate.nodeRedVersion(),
                "-DestinationZip", target.toString(), "-CacheRoot", cacheRoot.toString())
                .directory(installer.getParent().toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            if (!process.waitFor(90, TimeUnit.MINUTES)) {
                process.destroyForcibly(); process.waitFor();
                throw new IOException("Node-RED 官方源安装超时");
            }
            String output = Files.exists(log) ? Files.readString(log) : "";
            for (String line : output.lines().toList()) if (line.startsWith("PROGRESS|")) progress.accept(0L, null);
            if (process.exitValue() != 0 || !output.contains("NODE_RED_INSTALLER_OK")) {
                String lastOutput = output.lines().filter(line -> !line.isBlank()).reduce((first, second) -> second).orElse("无安装器输出");
                throw new IOException("Node-RED 官方源安装失败：" + (lastOutput.length() > 500 ? lastOutput.substring(0, 500) : lastOutput));
            }
        } catch (InterruptedException cancelled) {
            process.destroyForcibly(); Thread.currentThread().interrupt(); throw cancelled;
        } finally {
            Files.deleteIfExists(log);
        }
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Node-RED 安装器未生成候选组件");
        SecurePaths.checkAncestors(target);
        long size = Files.size(target);
        if (size <= 0 || size > 512L * 1024 * 1024) { Files.deleteIfExists(target); throw new IOException("Node-RED 候选组件超过安全大小限制"); }
        String sha256 = SecurePaths.sha256(target);
        return new NodeRedStore.Release(candidate.schemaVersion(), candidate.buildId(), candidate.platform(),
                candidate.nodeVersion(), candidate.nodeRedVersion(), candidate.fileName(), size, sha256);
    }
}
