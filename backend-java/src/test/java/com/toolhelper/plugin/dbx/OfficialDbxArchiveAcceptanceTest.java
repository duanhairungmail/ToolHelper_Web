package com.toolhelper.plugin.dbx;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.LocalDataRoot;
import com.toolhelper.plugin.electerm.ArchiveExtractor;
import com.toolhelper.support.*;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static com.toolhelper.plugin.electerm.PluginModels.*;

/** 指定本地实包才执行；只校验/解压，不启动 GUI，也不代表真实数据库连接验收。 */
@EnabledIfSystemProperty(named = "toolhelper.dbx.archive", matches = ".+")
class OfficialDbxArchiveAcceptanceTest {
    @TempDir Path root;
    @Test void verifiesOfficialArchiveLayoutMarkerMetadataAndExecutableHash() throws Exception {
        Path archive = Path.of(System.getProperty("toolhelper.dbx.archive"));
        var fixture = switch (archive.getFileName().toString()) {
            case "DBX_0.6.72_x64-portable.zip" -> new OfficialPackage("v0.6.72", "0.6.72-beta.20261119.2", 45_910_741L,
                    "e1fa98463fa89b647f9358ed944d6e1924cee9b2c754c54926de443f722b50a9",
                    "f658f6fa855f72bacf0920083fd1f740f24e6eb5900227de9fc2cd519ade8465");
            case "DBX_0.6.77_x64-portable.zip" -> new OfficialPackage("v0.6.77", "0.6.77-beta.20261201.1", 46_657_322L,
                    "2c379701ecac6fb20e7de25e966b94e02de8a38f6f5d906134a44fb767653ac1",
                    "bb1ed478f3a4e780fc44fb1090a392251158d653e34eb097e5069b71b099ac0a");
            case "DBX_0.6.81_x64-portable.zip" -> new OfficialPackage("v0.6.81", "0.6.81-beta.20261214.1", 51_054_466L,
                    "4a3657794f939b06602efe4a31d6c2ddec4c7489cd69e720fc8002ac3af8165a",
                    "653e836fb7ac84d9d91843e71c457bdf48c72fc0af90c3b5193a956f3864fdb9");
            default -> throw new IllegalArgumentException("没有对应的官方包验收记录：" + archive.getFileName());
        };
        assertEquals(fixture.size(), Files.size(archive));
        assertEquals(fixture.sha(), SecurePaths.sha256(archive));
        String name = archive.getFileName().toString();
        var props = new ToolHelperProperties(root.toString(), List.of(), 512L << 20, 2L << 30, 1L << 30, 30000, 24, 2L << 30, 7, 1000);
        try (var data = new LocalDataRoot(props);
             var store = new DbxInstallationStore(props, new JsonFiles(new JsonMapper()), data)) {
            var files = new ArchiveExtractor(props).extract(archive, name, store.current().resolve("app"));
            var manifest = store.makeCandidate(store.current(), new Asset(1, fixture.tag(), 2, name, fixture.size(), fixture.sha(),
                    "https://github.com/t8y2/dbx/releases/download/" + fixture.tag() + "/" + name), files);
            store.verifyOwnedFiles(manifest);
            assertEquals(fixture.exeSha(), SecurePaths.sha256(store.executable(manifest)));
            assertEquals(fixture.build(), store.requireInstalled().packageVersion());
            assertEquals(0, Files.size(store.current().resolve("app/portable.dbx")));
            assertFalse(Files.exists(store.current().resolve("app/data")));
        }
    }

    private record OfficialPackage(String tag, String build, long size, String sha, String exeSha) {}
}
