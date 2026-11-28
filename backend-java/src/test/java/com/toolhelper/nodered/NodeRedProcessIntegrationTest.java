package com.toolhelper.nodered;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.LocalDataRoot;
import com.toolhelper.plugin.electerm.ArchiveExtractor;
import com.toolhelper.support.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** 显式开启的真实独立产物验收；隔离目录，不读取用户流程或接入生产设备。 */
@EnabledIfSystemProperty(named = "toolhelper.nodered.integration", matches = "true")
class NodeRedProcessIntegrationTest {
    @TempDir Path root;
    @Test void independentlyInstallsStartsAuthenticatesAndStopsTheRealHost() throws Exception {
        var defaults = ToolHelperProperties.forTests(root);
        var properties = new ToolHelperProperties(root.toString(), defaults.allowedOrigins(), defaults.supportedVersions(),
                536870912, 2147483648L, 1073741824, 30000, 24, 2147483648L, 7, 1000);
        var mapper = new JsonMapper(); var json = new JsonFiles(mapper);
        try (LocalDataRoot data = new LocalDataRoot(properties)) {
            var store = new NodeRedStore(data, properties, json, new ArchiveExtractor(properties), "../.runtime/nodered-artifacts");
            var process = new NodeRedProcess(store, json, mapper);
            try {
                store.install(store.release(), UUID.randomUUID().toString(), false);
                assertEquals("STOPPED", process.state());
                process.start(null, List.of("http://127.0.0.1:5173"));
                assertEquals("RUNNING", process.state());
                assertTrue(process.editorSession("http://127.0.0.1:5173").get("url").toString().contains("/bootstrap?ticket="));
                process.stop(); assertEquals("STOPPED", process.state());
                assertFalse(Files.exists(store.processRecord()));
            } finally { process.close(); }
        }
    }
}
