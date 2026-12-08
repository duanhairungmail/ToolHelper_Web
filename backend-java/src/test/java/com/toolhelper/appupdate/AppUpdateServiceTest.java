package com.toolhelper.appupdate;

import static org.junit.jupiter.api.Assertions.*;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.support.ApiException;
import com.toolhelper.support.JsonFiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class AppUpdateServiceTest {
    private static final String SHA = "ab".repeat(32);
    private static final String ZIP = "ToolHelper_Web_v1.0.2.zip";
    private final JsonMapper json = new JsonMapper();
    @TempDir Path data;

    @Test void selectsOnlyExactAssetsFromTheFixedRelease() {
        var service = service();
        for (String tag : List.of("1.0.2", "v1.0.2")) {
            var release = json.valueToTree(Map.of("id", 42, "tag_name", tag, "assets", List.of(
                    asset(tag, ZIP, 500), asset(tag, ZIP + ".sha256", 99))));
            var match = service.select(release);
            assertEquals("1.0.2", match.version());
            assertEquals(SHA, match.digest());
        }
        var wrongUrl = json.valueToTree(Map.of("id", 42, "tag_name", "1.0.2", "assets", List.of(
                asset("v1.0.2", ZIP, 500), asset("1.0.2", ZIP + ".sha256", 99))));
        assertThrows(ApiException.class, () -> service.select(wrongUrl));
        var duplicate = json.valueToTree(Map.of("id", 42, "tag_name", "1.0.2", "assets", List.of(
                asset("1.0.2", ZIP, 500), asset("1.0.2", ZIP, 500), asset("1.0.2", ZIP + ".sha256", 99))));
        assertThrows(ApiException.class, () -> service.select(duplicate));
    }

    @Test void bindsChecksumToTheExpectedFilenameAndApiDigest() {
        byte[] sidecar = (SHA.toUpperCase(java.util.Locale.ROOT) + "  " + ZIP + "\r\n").getBytes(StandardCharsets.US_ASCII);
        assertEquals(SHA, AppUpdateService.parseSidecar(sidecar, ZIP, SHA));
        assertThrows(ApiException.class, () -> AppUpdateService.parseSidecar(sidecar, "other.zip", SHA));
        assertThrows(ApiException.class, () -> AppUpdateService.parseSidecar(sidecar, ZIP, "cd".repeat(32)));
    }

    @Test void extractsExpectedPayloadAndRejectsManifestAndPathConflicts() throws IOException {
        var service = service();
        List<String> expected = managed("1.0.2");
        service.validateAndExtract(archive("valid", expected, expected), data.resolve("valid"), "1.0.2");
        assertEquals("1.0.2", Files.readString(data.resolve("valid/VERSION")));
        var extra = new ArrayList<>(expected);
        extra.add("unexpected.txt");
        assertThrows(IOException.class, () -> service.validateAndExtract(archive("unlisted", extra, expected), data.resolve("unlisted"), "1.0.2"));
        for (String unsafe : List.of("../escape.txt", "APP/sibling.txt", "runtime/NUL.txt")) {
            var paths = new ArrayList<>(expected);
            paths.add(unsafe);
            assertThrows(Exception.class, () -> service.validateAndExtract(archive(UUID.randomUUID().toString(), paths, paths),
                    data.resolve(UUID.randomUUID().toString()), "1.0.2"));
        }
        assertFalse(Files.exists(data.resolve("escape.txt")));
    }

    @Test void rejectsUnmanagedTargetsAndParentsBeforeShutdown() throws IOException {
        var service = service();
        Path root = data.resolve("installed"), payload = data.resolve("incoming");
        service.validateAndExtract(archive("old", managed("1.0.1"), managed("1.0.1")), root, "1.0.1");
        var files = new ArrayList<>(managed("1.0.2"));
        files.add("extra/new.txt");
        service.validateAndExtract(archive("new", files, files), payload, "1.0.2");
        assertTrue(service.checkInstallTargets(root, payload) > 0);
        Files.writeString(root.resolve("app/toolhelper-local-service-1.0.2.jar"), "unknown file");
        assertThrows(IOException.class, () -> service.checkInstallTargets(root, payload));
        Path other = data.resolve("other");
        service.validateAndExtract(archive("other", managed("1.0.1"), managed("1.0.1")), other, "1.0.1");
        Files.writeString(other.resolve("extra"), "not a directory");
        assertThrows(IOException.class, () -> service.checkInstallTargets(other, payload));
    }

    @Test void restartMarksInterruptedDownloadWithoutResumingIt() throws IOException {
        String id = UUID.randomUUID().toString();
        Path task = data.resolve("app-update").resolve(id);
        new JsonFiles(json).write(task.resolve(".task.json"), Map.of("taskId", id, "version", "1.0.2",
                "status", "DOWNLOADING", "updatedAt", Instant.now().toString()));
        Files.writeString(task.resolve("partial.zip"), "fixture");
        var service = service();
        service.recoverTasks();
        assertEquals("INTERRUPTED", service.task(id).status());
        assertFalse(Files.exists(task.resolve("partial.zip")));
    }

    @Test void maintenanceRefusesNewBusinessRequestsAfterApplyCommits() {
        var gate = new AppUpdateMaintenance();
        assertTrue(gate.enterRequest());
        try {
            assertFalse(CompletableFuture.supplyAsync(gate::begin).join());
        } finally { gate.leaveRequest(); }
        assertTrue(gate.begin());
        try { gate.commit(); } finally { gate.end(); }
        assertFalse(gate.enterRequest());
        assertFalse(gate.begin());
    }

    private AppUpdateService service() {
        return new AppUpdateService(null, ToolHelperProperties.forTests(data), json, null,
                new AppUpdateMaintenance(), "1.0.1", "", "", "", 1024, null);
    }

    private static Map<String, Object> asset(String tag, String name, int size) {
        return Map.of("name", name, "size", size, "digest", "sha256:" + SHA, "browser_download_url",
                "https://github.com/duanhairungmail/ToolHelper_Web/releases/download/" + tag + "/" + name);
    }

    private static List<String> managed(String version) {
        return List.of("VERSION", "install-manifest.json", "ToolHelper_Web.exe", "uninstall.exe",
                "runtime/jre/bin/javaw.exe", "app/toolhelper-local-service-" + version + ".jar");
    }

    private Path archive(String name, List<String> entries, List<String> manifest) throws IOException {
        Path path = data.resolve(name + ".zip");
        String jar = entries.stream().filter(entry -> entry.endsWith(".jar")).findFirst().orElseThrow();
        String version = jar.substring("app/toolhelper-local-service-".length(), jar.length() - 4);
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (String entry : entries) {
                zip.putNextEntry(new ZipEntry("ToolHelper_Web/" + entry));
                byte[] bytes = entry.equals("install-manifest.json")
                        ? json.writeValueAsBytes(Map.of("schemaVersion", 1, "files", manifest))
                        : (entry.equals("VERSION") ? version : "fixture").getBytes(StandardCharsets.UTF_8);
                zip.write(bytes);
                zip.closeEntry();
            }
        }
        return path;
    }
}
