package com.toolhelper.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 供本机启动器检查就绪状态并请求优雅停止；停止接口仅在发布启动器提供令牌时启用。 */
@RestController
@RequestMapping("/internal")
public class RuntimeController {
    private final ConfigurableApplicationContext context;
    private final String shutdownToken;
    private final String version;

    public RuntimeController(ConfigurableApplicationContext context,
            @Value("${toolhelper.shutdown-token:}") String shutdownToken,
            @Value("${toolhelper.app-version:0.1.0}") String version) {
        this.context = context;
        this.shutdownToken = shutdownToken;
        this.version = version;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health(HttpServletRequest request) {
        if (!isLocalRequest(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        return ResponseEntity.ok(Map.of(
                "application", "ToolHelper_Web", "version", version, "status", "READY",
                "pid", Long.toString(ProcessHandle.current().pid())));
    }

    @PostMapping("/shutdown")
    public ResponseEntity<Void> shutdown(HttpServletRequest request,
            @RequestHeader(value = "X-ToolHelper-Shutdown", required = false) String provided) {
        if (shutdownToken.isBlank()) return ResponseEntity.notFound().build();
        if (!isLocalRequest(request) || provided == null || !MessageDigest.isEqual(
                shutdownToken.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        // 先返回成功响应，再异步关闭 Spring 上下文，避免请求线程在写回响应前被停止。
        Thread shutdown = new Thread(() -> {
            try { Thread.sleep(150); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            context.close();
        }, "toolhelper-graceful-shutdown");
        shutdown.setDaemon(false);
        shutdown.start();
        return ResponseEntity.accepted().build();
    }

    private static boolean isLocalRequest(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String host = request.getHeader("Host");
        int port = request.getLocalPort();
        boolean allowedHost = host != null && java.util.Set.of(
                "127.0.0.1:" + port, "localhost:" + port, "[::1]:" + port).contains(host);
        try {
            return allowedHost && remote != null && InetAddress.getByName(remote).isLoopbackAddress();
        } catch (UnknownHostException invalidAddress) {
            return false;
        }
    }
}
