package com.toolhelper.controller;

import jakarta.servlet.http.HttpServletRequest;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RuntimeControllerTest {
    @Test void healthRequiresLoopbackAndReportsVersion() {
        var context = mock(ConfigurableApplicationContext.class);
        var controller = new RuntimeController(context, "secret", "1.0.0");
        var local = request("127.0.0.1");
        assertEquals("READY", controller.health(local).getBody().get("status"));
        assertEquals("1.0.0", controller.health(local).getBody().get("version"));
        assertEquals(Long.toString(ProcessHandle.current().pid()), controller.health(local).getBody().get("pid"));
        assertEquals(HttpStatus.FORBIDDEN, controller.health(request("192.168.1.20")).getStatusCode());
    }

    @Test void shutdownRequiresConfiguredSecretAndLoopback() throws Exception {
        var context = mock(ConfigurableApplicationContext.class);
        var controller = new RuntimeController(context, "secret", "1.0.0");
        assertEquals(HttpStatus.FORBIDDEN, controller.shutdown(request("127.0.0.1"), "wrong").getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.shutdown(request("192.168.1.20"), "secret").getStatusCode());
        assertEquals(HttpStatus.ACCEPTED, controller.shutdown(request("127.0.0.1"), "secret").getStatusCode());
        verify(context, timeout(TimeUnit.SECONDS.toMillis(2))).close();
    }

    @Test void developmentServiceDoesNotExposeShutdown() {
        var controller = new RuntimeController(mock(ConfigurableApplicationContext.class), "", "0.1.0");
        assertEquals(HttpStatus.NOT_FOUND, controller.shutdown(request("127.0.0.1"), "anything").getStatusCode());
    }

    private static HttpServletRequest request(String remote) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(remote); request.setLocalPort(18081); request.addHeader("Host", "127.0.0.1:18081");
        return request;
    }
}
