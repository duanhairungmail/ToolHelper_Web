package com.toolhelper.nodered;

import com.toolhelper.support.ApiException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class NodeRedReleaseClientTest {
    private final JsonMapper mapper = new JsonMapper();

    @Test void selectsStableLatestAndCreatesAppManagedCandidate() throws Exception {
        var release = NodeRedReleaseClient.selectLatest(mapper.readTree("""
                {"version":"5.1.2","engines":{"node":">=20.0.0"}}
                """));
        assertEquals("5.1.2", release.nodeRedVersion());
        assertEquals("win-x64", release.platform());
        assertEquals(24, release.buildId().length());
        assertTrue(release.fileName().contains(release.buildId()));
    }

    @Test void rejectsPrereleaseAndNodeRuntimeIncompatibleLatest() throws Exception {
        assertEquals("NODERED_VERSION_INVALID", assertThrows(ApiException.class,
                () -> NodeRedReleaseClient.selectLatest(mapper.readTree("""
                        {"version":"5.2.0-rc.1","engines":{"node":">=20"}}
                        """))).code());
        assertEquals("NODERED_NODE_VERSION_UNSUPPORTED", assertThrows(ApiException.class,
                () -> NodeRedReleaseClient.selectLatest(mapper.readTree("""
                        {"version":"6.0.0","engines":{"node":">=24.0.0"}}
                        """))).code());
    }
}
