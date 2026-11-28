package com.toolhelper.nodered;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.LocalDataRoot;
import com.toolhelper.plugin.electerm.ArchiveExtractor;
import com.toolhelper.support.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class NodeRedStoreTest {
    @TempDir Path root;
    LocalDataRoot data;
    NodeRedStore store;
    JsonFiles json = new JsonFiles(new JsonMapper());
    ToolHelperProperties properties;
    @BeforeEach void setUp() throws Exception {
        properties = ToolHelperProperties.forTests(root.resolve("data"));
        data = new LocalDataRoot(properties);
        store = new NodeRedStore(data, properties, json, new ArchiveExtractor(properties), root.resolve("artifacts").toString());
        Files.createDirectories(root.resolve("artifacts"));
    }
    @AfterEach void close() throws Exception { data.close(); }
    private NodeRedStore.Release release(String id) throws Exception {
        String name = "toolhelper-nodered-" + id + "-win-x64.zip";
        Path path = root.resolve("artifacts").resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (String file : List.of("app/node/node.exe", "app/host/server.cjs", "app/host/security.cjs", "app/host/package-lock.json",
                    "app/host/node_modules/node-red/package.json", "app/host/public/bridge.js")) {
                zip.putNextEntry(new ZipEntry(file)); zip.write(id.getBytes()); zip.closeEntry();
            }
        }
        var release = new NodeRedStore.Release(1, id, "win-x64", "22.23.5", "5.0.10", name, Files.size(path), SecurePaths.sha256(path));
        json.write(root.resolve("artifacts/release.json"), release); return release;
    }
    @Test void updateAndRemovePreserveFlowsSecretsAndFullSnapshot() throws Exception {
        var old = store.install(release("a".repeat(24)), UUID.randomUUID().toString(), false);
        var secrets = store.secrets();
        Files.writeString(store.userDir().resolve("flows.json"), "[{\"id\":\"kept\"}]");
        String task = UUID.randomUUID().toString();
        var next = store.install(release("b".repeat(24)), task, true);
        assertNotEquals(old.revision(), next.revision()); assertEquals(secrets, store.secrets());
        assertTrue(Files.readString(store.dataRoot().resolve("snapshots/" + task + "/user-data/flows.json")).contains("kept"));
        store.remove(UUID.randomUUID().toString());
        assertNull(store.installed()); assertEquals(secrets, store.secrets()); assertTrue(store.hasFlows());
    }
    @Test void rejectsAlteredArtifactAndUnknownInstalledFilesBeforeChanges() throws Exception {
        var old = store.install(release("a".repeat(24)), UUID.randomUUID().toString(), false);
        var candidate = release("b".repeat(24));
        Files.writeString(root.resolve("artifacts").resolve(candidate.fileName()), "altered");
        assertEquals("NODERED_CHECKSUM_MISMATCH", assertThrows(ApiException.class,
                () -> store.install(candidate, UUID.randomUUID().toString(), true)).code());
        assertEquals(old.revision(), store.installed().revision());
        Files.writeString(store.current().resolve("user-notes.txt"), "keep me");
        assertEquals("NODERED_UNKNOWN_FILES", assertThrows(ApiException.class, () -> store.remove(UUID.randomUUID().toString())).code());
        assertEquals("keep me", Files.readString(store.current().resolve("user-notes.txt")));
    }
    @Test void refusesToReplaceMissingCredentialSecretAndRecognizesEmptyFlowArray() throws Exception {
        Files.createDirectories(store.userDir());
        Files.writeString(store.userDir().resolve("flows_cred.json"), "{}");
        assertEquals("NODERED_CREDENTIAL_SECRET_MISSING", assertThrows(ApiException.class, store::secrets).code());
        Files.writeString(store.userDir().resolve("flows.json"), "[  ]\n"); assertFalse(store.hasFlows());
    }
    @Test void recoversMovedOldProgramWithoutOverwritingUserData() throws Exception {
        var old = store.install(release("a".repeat(24)), UUID.randomUUID().toString(), false);
        store.secrets(); Files.writeString(store.userDir().resolve("flows.json"), "[{\"id\":\"latest\"}]");
        String task = UUID.randomUUID().toString();
        json.write(store.pluginRoot().resolve("transaction.json"), new NodeRedStore.Transaction("INSTALL", UUID.randomUUID().toString(), task, true));
        Files.move(store.current(), store.backups().resolve(task), StandardCopyOption.ATOMIC_MOVE);
        NodeRedStore recovered = new NodeRedStore(data, properties, json, new ArchiveExtractor(properties), root.resolve("artifacts").toString());
        assertFalse(recovered.recoveryRequired()); assertEquals(old.revision(), recovered.installed().revision());
        assertTrue(Files.readString(recovered.userDir().resolve("flows.json")).contains("latest"));
    }
    @Test void corruptJournalBlocksFurtherMutationAndKeepsEvidence() throws Exception {
        Files.writeString(store.pluginRoot().resolve("transaction.json"), "broken");
        var recovered = new NodeRedStore(data, properties, json, new ArchiveExtractor(properties), root.resolve("artifacts").toString());
        assertTrue(recovered.recoveryRequired()); assertThrows(ApiException.class, recovered::requireHealthy);
        assertTrue(Files.exists(recovered.pluginRoot().resolve("transaction.json")));
    }
    @Test void rejectsPidReuseAndForeignProcessOwnership() {
        var own = ProcessHandle.current();
        var fake = new NodeRedProcess.ProcessRecord(own.pid(), own.info().startInstant().orElseThrow().toString(),
                store.executable().toString(), store.host().toString(), UUID.randomUUID().toString(), 18088);
        assertFalse(NodeRedProcess.matches(own, fake));
    }
}

