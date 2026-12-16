package com.toolhelper.plugin.dbx;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.*;
import com.toolhelper.support.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import static com.toolhelper.plugin.electerm.PluginModels.*;

/** DBX 根目录平铺便携包；完整 data 由公共事务整体保留。 */
@Component
public class DbxInstallationStore extends ManagedInstallationStore {
    private static final Set<String> REQUIRED_FILES = Set.of("DBX.exe", "portable.dbx", "portable-update.json", "LICENSE", "README.md");

    // v0.6.81 实包新增 NOTICE。只允许这一项差异，旧安装仍按原清单校验。
    private static boolean supportedFiles(List<String> files) {
        Set<String> names = new HashSet<>(files);
        return names.size() == files.size() && names.containsAll(REQUIRED_FILES)
                && names.size() == REQUIRED_FILES.size() + (names.contains("NOTICE") ? 1 : 0);
    }
    private static final Pattern BUILD_SUFFIX = Pattern.compile("-beta\\.[0-9]{8}\\.[1-9][0-9]*");

    public static String installedPackageVersion(InstallManifest manifest) {
        if (manifest == null) return null;
        if (manifest.packageVersion() != null) return manifest.packageVersion();
        // 旧清单没有 packageVersion；v0.6.72 只曾接受这个已校验的构建。
        return "0.6.72".equals(OfficialReleaseClient.version(manifest.tag())) ? "0.6.72-beta.20261119.2" : null;
    }

    private static boolean matchesRelease(String tag, String build) {
        String release = OfficialReleaseClient.version(tag);
        // GitHub 正式发行可复用同版本构建，例如 v0.6.77 的 0.6.77-beta.20261201.1。
        return build.equals(release) || (build.startsWith(release + "-")
                && BUILD_SUFFIX.matcher(build.substring(release.length())).matches());
    }

    public DbxInstallationStore(ToolHelperProperties properties, JsonFiles json, LocalDataRoot root) throws IOException {
        super(properties, json, root, false, "dbx", "dbx-portable-v1");
    }

    @Override protected void validateLayout(Path installation, InstallManifest manifest, Set<String> inventory) throws IOException {
        if (!"app/DBX.exe".equals(manifest.executable()) || !"app/data".equals(manifest.userData())
                || !supportedFiles(manifest.packageFiles())
                || (manifest.packageVersion() != null && !matchesRelease(manifest.tag(), manifest.packageVersion()))
                || manifest.packageHashes() == null || !manifest.packageHashes().keySet().equals(new HashSet<>(manifest.packageFiles()))) {
            throw new IOException("DBX 便携布局或文件摘要清单不正确");
        }
        for (String file : manifest.packageFiles()) {
            if (!Files.isRegularFile(relative(installation.resolve("app"), file), LinkOption.NOFOLLOW_LINKS)
                    || !manifest.packageHashes().getOrDefault(file, "").matches("[0-9a-f]{64}")) throw new IOException("DBX 包文件缺失或摘要无效");
        }
        if (Files.exists(installation.resolve("app/uninstall.exe"), LinkOption.NOFOLLOW_LINKS)) throw new IOException("DBX 出现非便携安装标记");
    }

    @Override public InstallManifest makeCandidate(Path candidate, Asset asset, List<String> files) throws IOException {
        if (!supportedFiles(files)) {
            throw new ApiException(422, "PLUGIN_LAYOUT_UNSUPPORTED", "DBX 包不符合已适配的根目录平铺便携布局");
        }
        Path app = candidate.resolve("app");
        var metadata = json.read(app.resolve("portable-update.json"), tools.jackson.databind.JsonNode.class);
        String build = metadata.path("version").asString();
        if (Files.size(app.resolve("portable.dbx")) != 0 || metadata.path("schema_version").asInt() != 1 || !"x64".equals(metadata.path("arch").asString())
                || !matchesRelease(asset.tag(), build)
                || !"DBX.exe".equals(metadata.path("executable").asString())
                || !SecurePaths.sha256(app.resolve("DBX.exe")).equals(metadata.path("executable_sha256").asString())) {
            throw new ApiException(422, "PLUGIN_LAYOUT_UNSUPPORTED", "DBX 便携标记、包内版本、架构或 EXE 摘要不符");
        }
        Map<String, String> hashes = new LinkedHashMap<>();
        for (String file : files) hashes.put(file, SecurePaths.sha256(relative(app, file)));
        InstallManifest manifest = new InstallManifest("dbx", asset.releaseId(), asset.tag(), asset.assetId(),
                asset.name(), asset.sha256(), "app/DBX.exe", "app/data", "dbx-portable-v1",
                UUID.randomUUID().toString(), Instant.now(), List.copyOf(files), Map.copyOf(hashes), build);
        json.write(candidate.resolve("install.json"), manifest);
        readManifest(candidate);
        return manifest;
    }

    @Override public void verifyOwnedFiles(InstallManifest manifest) throws IOException {
        super.verifyOwnedFiles(manifest);
        verifyHashes(manifest);
    }

    @Override public Path executable(InstallManifest manifest) throws IOException {
        verifyHashes(manifest);
        return super.executable(manifest);
    }

    private void verifyHashes(InstallManifest manifest) throws IOException {
        for (String file : manifest.packageFiles()) {
            if (!SecurePaths.sha256(relative(current().resolve("app"), file)).equals(manifest.packageHashes().get(file))) {
                throw new ApiException(409, "PLUGIN_FILES_CHANGED", "DBX 程序文件已被外部修改或自更新，请核对后再操作；用户数据已保留");
            }
        }
    }
}
