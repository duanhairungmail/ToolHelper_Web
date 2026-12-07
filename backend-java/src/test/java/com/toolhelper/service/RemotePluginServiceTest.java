package com.toolhelper.service;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.OfficialDownloadClient;
import com.toolhelper.plugin.electerm.*;
import com.toolhelper.support.*;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.zip.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static com.toolhelper.plugin.electerm.PluginModels.*;

class RemotePluginServiceTest {
    @TempDir Path root;
    private final JsonMapper json = new JsonMapper();
    private ToolHelperProperties properties;
    private TestStore store;
    private TestRelease releases;
    private TestProcesses processes;
    private TaskCoordinator tasks;
    private RemotePluginService service;
    private Asset asset;
    private OfficialDownloadClient downloads;
    private boolean portableAvailable = true;
    @BeforeEach void setUp() throws Exception {
        properties = ToolHelperProperties.forTests(root);
        Path archive = root.resolve("fixture.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("package/electerm.exe")); zip.write("fixture-exe".getBytes()); zip.closeEntry();
        }
        String name = "electerm-6.3.6-win-x64-portable.zip";
        asset = new Asset(1, "v6.3.6", 2, name, Files.size(archive), SecurePaths.sha256(archive),
                "https://github.com/electerm/electerm/releases/download/v6.3.6/" + name);
        downloads = new OfficialDownloadClient(properties) {
            @Override public byte[] metadata(URI uri) {
                assertEquals(URI.create("https://api.github.com/repos/electerm/electerm/releases/latest"), uri);
                var assets = portableAvailable ? List.of(Map.of("id", asset.assetId(), "name", asset.name(),
                        "size", asset.size(), "digest", "sha256:" + asset.sha256(), "browser_download_url", asset.downloadUrl())) : List.of();
                return json.writeValueAsBytes(Map.of("id", asset.releaseId(), "tag_name", asset.tag(), "assets", assets));
            }
        };
        store = new TestStore(); releases = new TestRelease(archive); processes = new TestProcesses();
        tasks = new TaskCoordinator(store, new JsonFiles(json), properties);
        service = new RemotePluginService(store, releases, new ArchiveExtractor(properties), processes, tasks, properties, json);
    }
    @AfterEach void tearDown() throws Exception { tasks.close(); downloads.close(); store.close(); }
    private InstallManifest installOld() throws Exception {
        Files.createDirectories(store.current().resolve("app/package"));
        Files.writeString(store.current().resolve("app/package/electerm.exe"), "old-exe");
        return store.makeCandidate(store.current(), new Asset(1, "v5.12.6", 2, "old.zip", 1, "a".repeat(64), "https://github.com/old"), List.of("package/electerm.exe"));
    }
    private TaskRecord await(Map<String, Object> response) throws Exception {
        String id = (String) response.get("taskId");
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (tasks.active() != null && System.nanoTime() < deadline) Thread.sleep(10);
        assertNull(tasks.active(), "后台任务应在期限内结束");
        return tasks.get(id);
    }
    private MutationRequest request(InstallManifest old) throws Exception {
        var selection = service.checkUpdate();
        assertEquals(asset.tag(), selection.get("latestVersion"));
        assertEquals(true, selection.get("compatible"));
        return new MutationRequest((String) selection.get("releaseSelectionId"), old == null ? null : old.revision(), true);
    }
    @Test void installsOfficialLatestAndDispatchesConnection() throws Exception {
        var body = request(null);
        Map<String, Object> response = service.mutate("INSTALL", body, "install-request-key");
        assertEquals("SUCCEEDED", await(response).status());
        assertEquals(response.get("taskId"), service.mutate("INSTALL", body, "install-request-key").get("taskId"));
        assertEquals(1, releases.downloads);
        assertEquals("INSTALLED", service.status().get("state"));
        assertEquals(asset.tag(), store.requireInstalled().tag());
        assertEquals("UP_TO_DATE", service.checkUpdate().get("result"));
        var connection = service.localAction("CONNECT", new ConnectionRequest("SFTP", "2001:db8::1", 2222, "user"), "latest-connect-key");
        assertEquals("CONNECTION_REQUESTED", connection.get("status"));
        assertEquals(List.of(store.executable(store.requireInstalled()).toString(), "--tp", "ssh",
                "--opts", "{\"host\":\"2001:db8::1\",\"port\":2222,\"username\":\"user\",\"enableSftp\":true}", "--sftp-only"), processes.startedCommand);
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(ApiException.class,
                () -> service.localAction("LAUNCH", null, "install-request-key")).code());
    }
    @Test void missingLatestPortablePackageLeavesOldInstallationInPlace() throws Exception {
        InstallManifest old = installOld();
        portableAvailable = false;
        assertEquals("ASSET_NOT_FOUND", assertThrows(ApiException.class, service::checkUpdate).code());
        assertEquals(old.revision(), store.requireInstalled().revision());
    }
    @Test void failedDownloadLeavesOldInstallationUsable() throws Exception {
        InstallManifest old = installOld(); releases.fail = true;
        TaskRecord result = await(service.mutate("UPDATE", request(old), "failed-download-key"));
        assertEquals("FAILED", result.status());
        assertEquals(old.revision(), store.requireInstalled().revision());
        assertEquals("old-exe", Files.readString(store.executable(old)));
    }
    @Test void failureAfterSwitchRestoresOldAndStatusWorksDuringSwitch() throws Exception {
        InstallManifest old = installOld(); store.failAfterNewMove = true;
        AtomicBoolean statusReadable = new AtomicBoolean();
        store.afterOldMove = () -> {
            try { statusReadable.set(service.status().get("state").equals("INSTALLED")); }
            catch (IOException failure) { throw new UncheckedIOException(failure); }
        };
        TaskRecord result = await(service.mutate("UPDATE", request(old), "failed-switch-key"));
        assertEquals("FAILED", result.status());
        assertTrue(statusReadable.get());
        assertEquals(old.revision(), store.requireInstalled().revision());
        assertFalse(Files.exists(store.journalPath()));
    }
    @Test void updateAndUninstallPreserveDataInIsolatedFixture() throws Exception {
        InstallManifest old = installOld();
        Path data = store.relative(store.current(), old.userData()); Files.createDirectories(data);
        Files.writeString(data.resolve("db"), "user-data");
        TaskRecord update = await(service.mutate("UPDATE", request(old), "successful-update-key"));
        assertEquals("SUCCEEDED", update.status());
        InstallManifest installed = store.requireInstalled();
        assertEquals(asset.tag(), installed.tag());
        assertEquals("user-data", Files.readString(store.relative(store.current(), installed.userData()).resolve("db")));
        assertTrue(Files.exists(Path.of((String) update.result().get("backupDirectory"))));
        TaskRecord uninstall = await(service.mutate("UNINSTALL", request(installed), "fixture-uninstall-key"));
        assertEquals("SUCCEEDED", uninstall.status());
        assertEquals("NOT_INSTALLED", store.inspect().state());
        assertEquals("user-data", Files.readString(Path.of((String) uninstall.result().get("preservedDirectory")).resolve("db")));
    }
    @Test void blocksBusyAndRejectsStaleRevision() throws Exception {
        InstallManifest old = installOld();
        assertEquals("INSTALL_REVISION_CONFLICT", assertThrows(ApiException.class, () -> service.mutate("UPDATE",
                new MutationRequest("selection", "stale", true), "stale-revision-key")).code());
        TaskRecord claimed = tasks.claim("UPDATE", "claimed-task-key", "fingerprint");
        assertEquals("PLUGIN_BUSY", assertThrows(ApiException.class, () -> service.localAction("LAUNCH", null, "launch-while-busy-key")).code());
        tasks.execute(claimed.taskId(), () -> Map.of());
    }
    @Test void keepsBusinessStatusAndAllowsDiagnosticDirectoryDuringRecovery() throws Exception {
        installOld(); processes.failLaunch = true;
        ApiException launch = assertThrows(ApiException.class, () -> service.localAction("LAUNCH", null, "launch-error-key"));
        assertEquals(409, launch.status());
        assertEquals("PLUGIN_INSTANCE_CONFLICT", launch.code());
        store.recoveryRequired("fixture recovery");
        assertEquals("OPEN_REQUESTED", service.localAction("OPEN_DIRECTORY", null, "diagnostic-open-key").get("status"));
        assertEquals(store.pluginRoot(), processes.opened);
        assertEquals("RECOVERY_REQUIRED", assertThrows(ApiException.class, () -> service.localAction("LAUNCH", null, "recovery-launch-key")).code());
    }
    private class TestStore extends InstallationStore {
        boolean failAfterNewMove;
        Runnable afterOldMove;
        TestStore() throws IOException { super(RemotePluginServiceTest.this.properties, new JsonFiles(RemotePluginServiceTest.this.json)); }
        @Override public void move(Path from, Path to) throws IOException {
            super.move(from, to);
            if (from.equals(current()) && to.startsWith(backupRoot()) && afterOldMove != null) afterOldMove.run();
            if (failAfterNewMove && from.getFileName().toString().equals("candidate") && to.equals(current())) throw new IOException("模拟切换后失败");
        }
    }
    private class TestRelease extends ReleaseClient {
        final Path archive; boolean fail; int downloads;
        TestRelease(Path archive) { super(RemotePluginServiceTest.this.properties, RemotePluginServiceTest.this.json, RemotePluginServiceTest.this.downloads); this.archive = archive; }
        @Override public void download(Asset asset, Path target, BiConsumer<Long, Long> progress) throws IOException {
            downloads++;
            if (fail) throw new IOException("模拟下载中断");
            Files.copy(archive, target); progress.accept(asset.size(), asset.size());
        }
    }
    private class TestProcesses extends ProcessAdapter {
        boolean failLaunch; Path opened; List<String> startedCommand;
        TestProcesses() { super(json); }
        @Override public void requireDesktop() {}
        @Override public void requireStopped(Path path) {}
        @Override public ProcessObservation observe(Path path) { return new ProcessObservation("NOT_OBSERVED", List.of(), false); }
        @Override public Map<String, Object> launch(Path exe, Path data) {
            if (failLaunch) throw new ApiException(409, "PLUGIN_INSTANCE_CONFLICT", "模拟其他安装运行中");
            return Map.of("status", "LAUNCH_REQUESTED");
        }
        @Override protected long start(List<String> command, Path workDirectory, Path dataPath) {
            startedCommand = command;
            return 1L;
        }
        @Override public Map<String, Object> openDirectory(Path path) { opened = path; return Map.of("status", "OPEN_REQUESTED"); }
    }
}
