package com.toolhelper.kylin;

import com.toolhelper.support.ApiException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static com.toolhelper.kylin.KylinModels.*;
import static org.junit.jupiter.api.Assertions.*;

class KylinOptimizationTest {
    @TempDir Path root;
    private static Map<String, String> missing(List<String> paths) {
        var state = new LinkedHashMap<String, String>();
        for (int i = 0; i < paths.size(); i++) state.put("file." + i, "MISSING");
        return state;
    }
    @Test void formerlyReadOnlyPoliciesCanBeSelectedAndServicesAreStoppedAndMasked() {
        var selected = KylinPolicyCatalog.selected(List.of("activation", "updates", "audit", "storage"));
        assertTrue(selected.stream().noneMatch(KylinPolicyCatalog.Optimization::readOnly));
        var units = KylinPolicyCatalog.units("optimization", selected);
        assertTrue(units.contains("kylin-source-update-timer.service"));
        var before = new LinkedHashMap<String, String>();
        for (int i = 0; i < units.size(); i++) before.put("unit." + i, "loaded|active|enabled");
        var plan = new Plan("p", "c", "fixture", "optimization", "APPLY", "r", List.of(), List.of(), List.of(), "b", Instant.now());
        var prepared = new KylinPlanService.Prepared(plan, List.of(), List.of(), units, before, selected, null, null);
        String script = KylinExecutor.apply(prepared, List.of(), "/tmp/fixture");
        for (String unit : units) {
            assertTrue(script.contains("systemctl disable --now '" + unit + "'"));
            assertTrue(script.contains("systemctl mask '" + unit + "'"));
        }
    }
    @Test void sessionPreservesExistingDisabledFilesAndRejectsConflictingOrLostEntries() {
        assertFalse(KylinPolicyCatalog.selected(List.of("session")).getFirst().readOnly());
        var paths = KylinSessionOptimization.paths(); var before = missing(paths);
        String entry = KylinSessionOptimization.ENTRIES.getFirst();
        String key = "file." + paths.indexOf(entry), disabled = "file." + paths.indexOf(entry + ".disabled");
        String attrs = "a".repeat(64) + "|644|0|0";
        before.put(key, attrs); KylinSessionOptimization.validate(before, paths);
        assertFalse(KylinSessionOptimization.compliant(before, paths));
        var after = new LinkedHashMap<>(before); after.put(key, "MISSING"); after.put(disabled, attrs);
        KylinSessionOptimization.verify(before, after, paths);
        assertTrue(KylinSessionOptimization.compliant(after, paths));
        assertFalse(KylinSessionOptimization.disable(after, paths).contains("mv --"));
        KylinSessionOptimization.verify(after, after, paths);
        before.put(disabled, attrs);
        assertEquals("KYLIN_AUTOSTART_CONFLICT", assertThrows(ApiException.class, () -> KylinSessionOptimization.validate(before, paths)).code());
        after.put(disabled, "MISSING");
        assertThrows(ApiException.class, () -> KylinSessionOptimization.verify(before, after, paths));
    }
    @Test void generatedSessionScriptRenamesRealFixtureAndDoesNotSwallowProcessErrors() throws Exception {
        Path bash = Path.of("D:/DevlopEnvironment/hermes-git/bin/bash.exe");
        Assumptions.assumeTrue(Files.isExecutable(bash));
        var paths = KylinSessionOptimization.paths(); var state = missing(paths);
        String entry = KylinSessionOptimization.ENTRIES.getFirst();
        state.put("file." + paths.indexOf(entry), "a".repeat(64) + "|644|0|0");
        Path source = root.resolve("autostart.desktop"); Files.writeString(source, "[Desktop Entry]\nExec=fixture\n");
        String command = KylinSessionOptimization.disable(state, paths).replace(entry, source.toString().replace('\\', '/'));
        Path script = root.resolve("session.sh");
        Files.writeString(script, "set -eu\npkill() { return 1; }\npgrep() { return 1; }\n" + command);
        var process = new ProcessBuilder(bash.toString(), script.toString().replace('\\', '/')).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), output);
        assertFalse(Files.exists(source)); assertEquals("[Desktop Entry]\nExec=fixture\n", Files.readString(Path.of(source + ".disabled")));
        Files.writeString(script, "set -eu\npkill() { return 2; }\npgrep() { return 1; }\n" + KylinSessionOptimization.disable(missing(paths), paths));
        process = new ProcessBuilder(bash.toString(), script.toString().replace('\\', '/')).redirectErrorStream(true).start();
        process.getInputStream().readAllBytes(); assertNotEquals(0, process.waitFor());
    }
}
