package com.toolhelper.appupdate;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class AppUpdateVersionTest {
    @Test void comparesNumericVersionSegmentsRatherThanText() {
        assertTrue(AppUpdateService.compareVersions("1.10.0", "1.9.9") > 0);
        assertEquals(0, AppUpdateService.compareVersions("1.2.3", "1.2.3"));
        assertTrue(AppUpdateService.compareVersions("2.0.0", "1.99.99") > 0);
    }

    @Test void acceptsOnlyStableThreePartVersions() {
        assertDoesNotThrow(() -> AppUpdateService.requireValidVersion("1.2.3"));
        assertThrows(RuntimeException.class, () -> AppUpdateService.requireValidVersion("v1.2.3"));
        assertThrows(RuntimeException.class, () -> AppUpdateService.requireValidVersion("1.2.3-rc.1"));
        assertThrows(RuntimeException.class, () -> AppUpdateService.requireValidVersion("01.2.3"));
    }
}
