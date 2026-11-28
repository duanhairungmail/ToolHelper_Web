package com.toolhelper.nodered;

import com.toolhelper.support.*;
import jakarta.annotation.PreDestroy;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 只管理有PID、启动时间、固定可执行文件与宿主参数共同证明归属的进程。 */
@Component
public class NodeRedProcess {
    public record ProcessRecord(long pid, String startedAt, String executable, String host, String instanceId, int port) {}
    private static final Logger LOG = LoggerFactory.getLogger(NodeRedProcess.class);
    private final NodeRedStore store;
    private final JsonFiles files;
    private final JsonMapper mapper;
    // 控制通道固定HTTP/1.1，避免JDK默认h2c Upgrade被宿主的WebSocket边界拒绝。
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .proxy(new java.net.ProxySelector() {
                @Override public List<java.net.Proxy> select(URI uri) { return List.of(java.net.Proxy.NO_PROXY); }
                @Override public void connectFailed(URI uri, SocketAddress address, IOException error) { LOG.warn("Node-RED本机控制连接失败"); }
            }).connectTimeout(Duration.ofSeconds(2)).build();
    private final Deque<String> logs = new ArrayDeque<>();
    private Process process;
    private ProcessRecord record;
    private String control;
    private volatile boolean portConflict;

    public NodeRedProcess(NodeRedStore store, JsonFiles files, JsonMapper mapper) {
        this.store = store; this.files = files; this.mapper = mapper;
    }
    private ProcessRecord recorded() throws IOException {
        if (record != null) return record;
        if (Files.exists(store.processRecord(), LinkOption.NOFOLLOW_LINKS)) {
            ProcessRecord candidate = files.read(store.processRecord(), ProcessRecord.class);
            UUID.fromString(candidate.instanceId()); Instant.parse(candidate.startedAt());
            if (candidate.port() < 1024 || candidate.port() > 65535 || candidate.pid() < 1
                    || !Path.of(candidate.executable()).equals(store.executable()) || !Path.of(candidate.host()).equals(store.host()))
                throw new IOException("进程记录与受管组件不符");
            record = candidate;
        }
        return record;
    }
    static boolean matches(ProcessHandle handle, ProcessRecord expected) {
        ProcessHandle.Info info = handle.info();
        return handle.isAlive() && info.startInstant().map(value -> value.toString().equals(expected.startedAt())).orElse(false)
                && info.command().map(value -> Path.of(value).toAbsolutePath().normalize().equals(Path.of(expected.executable()))).orElse(false)
                && info.arguments().map(args -> args.length == 1 && Path.of(args[0]).toAbsolutePath().normalize().equals(Path.of(expected.host()))).orElse(false);
    }
    private boolean owned(ProcessHandle handle, ProcessRecord expected) {
        if (matches(handle, expected)) return true;
        // Windows的JDK可能不提供arguments。当前Java亲自创建的Process是额外归属证据；
        // 重启后此对象不存在，绝不能只凭同名node.exe或PID认领残留进程。
        ProcessHandle.Info info = handle.info();
        return process != null && process.pid() == expected.pid() && process.isAlive()
                && info.startInstant().map(value -> value.toString().equals(expected.startedAt())).orElse(false)
                && info.command().map(value -> Path.of(value).toAbsolutePath().normalize().equals(Path.of(expected.executable()))).orElse(false);
    }
    public synchronized String state() throws IOException {
        ProcessRecord current = recorded();
        if (current == null) return "STOPPED";
        Optional<ProcessHandle> handle = ProcessHandle.of(current.pid());
        if (handle.isEmpty() || !handle.get().isAlive()) return "STOPPED";
        if (!owned(handle.get(), current)) return "OWNERSHIP_UNKNOWN";
        if (process == null || control == null) return "ORPHANED";
        try {
            Map<?, ?> health = control("status", false, null);
            if (!current.instanceId().equals(health.get("instanceId")) || ((Number) health.get("pid")).longValue() != current.pid()
                    || ((Number) health.get("port")).intValue() != current.port()) return "UNKNOWN";
            return Boolean.TRUE.equals(health.get("ready")) ? "RUNNING" : "STARTING";
        } catch (Exception error) { LOG.debug("Node-RED实例状态暂不可读 type={}", error.getClass().getSimpleName()); return "UNKNOWN"; }
    }
    public synchronized ProcessRecord currentRecord() throws IOException { return recorded(); }
    public synchronized void requireStopped() throws IOException {
        if (!state().equals("STOPPED")) throw new ApiException(409, "NODERED_STOP_REQUIRED", "请先停止引擎；归属或状态未知时不会替换/移除程序");
    }
    public synchronized void start(Integer requestedPort, List<String> origins) throws Exception {
        String existing = state();
        if (existing.equals("RUNNING")) return;
        if (!existing.equals("STOPPED")) throw new ApiException(409, "NODERED_PROCESS_UNCERTAIN", "发现未恢复的引擎，请先核对并停止受管进程后重开");
        if (requestedPort != null && (requestedPort < 1024 || requestedPort > 65535))
            throw new ApiException(400, "NODERED_PORT_INVALID", "端口范围为1024～65535");
        Map<String, String> secrets = store.secrets();
        for (int attempt = 0; attempt < 3; attempt++) {
            int port = requestedPort == null ? availablePort() : requestedPort;
            String instanceId = UUID.randomUUID().toString(); control = NodeRedStore.randomSecret(); portConflict = false;
            SecurePaths.checkAncestors(store.executable()); SecurePaths.checkAncestors(store.host());
            process = new ProcessBuilder(store.executable().toString(), store.host().toString())
                    .directory(store.host().getParent().toFile()).redirectErrorStream(true).start();
            ProcessHandle.Info info = process.info();
            try {
                record = new ProcessRecord(process.pid(), info.startInstant().orElseThrow().toString(),
                        store.executable().toString(), store.host().toString(), instanceId, port);
                files.write(store.processRecord(), record);
                InputStream output = process.getInputStream();
                Thread.ofPlatform().daemon().name("nodered-output").start(() -> drain(output));
                Map<String, Object> config = new LinkedHashMap<>(secrets);
                config.putAll(Map.of("port", port, "instanceId", instanceId, "userDir", store.userDir().toString(),
                        "controlToken", control, "allowedOrigins", origins));
                try (OutputStream stdin = process.getOutputStream()) {
                    stdin.write((mapper.writeValueAsString(config) + "\n").getBytes(StandardCharsets.UTF_8));
                }
                note("正在启动独立引擎，端口 " + port);
                long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
                while (process.isAlive() && System.nanoTime() < deadline) {
                    if (state().equals("RUNNING")) { note("引擎已通过实例与进程握手"); return; }
                    Thread.sleep(150);
                }
            } catch (Exception failure) {
                try { stop(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
            if (process.isAlive()) stop();
            if (requestedPort != null || !portConflict) throw new ApiException(503, "NODERED_START_FAILED", "独立引擎启动失败，请检查组件完整性及管理日志");
            note("端口绑定竞争，重新分配端口");
        }
        throw new ApiException(503, "NODERED_PORT_BUSY", "连续端口绑定失败，请检查本机监听状态");
    }
    private static int availablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) { return socket.getLocalPort(); }
    }
    private Map<?, ?> control(String path, boolean post, Object body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + record.port() + "/internal/" + path))
                .timeout(Duration.ofSeconds(3)).header("X-ToolHelper-Control", control);
        if (post) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body == null ? Map.of() : body)));
        HttpResponse<InputStream> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream input = response.body()) {
            byte[] bytes = input.readNBytes(8193);
            if (response.statusCode() != 200 || bytes.length > 8192) throw new IOException("宿主控制响应无效");
            return mapper.readValue(bytes, Map.class);
        }
    }
    public synchronized Map<String, Object> editorSession(String origin) throws Exception {
        if (!state().equals("RUNNING")) throw new ApiException(409, "NODERED_NOT_RUNNING", "引擎尚未就绪");
        Map<?, ?> ticket = control("session", true, Map.of("parentOrigin", origin));
        Object value = ticket.get("ticket");
        if (!(value instanceof String text) || !text.matches("[A-Za-z0-9_-]{43}")) throw new IOException("编辑器引导票据无效");
        String hostname = URI.create(origin).getHost();
        return Map.of("instanceId", record.instanceId(), "bridgeVersion", 1,
                "editorOrigin", "http://" + hostname + ":" + record.port(),
                "url", "http://" + hostname + ":" + record.port() + "/bootstrap?ticket=" + text);
    }
    public synchronized void stop() throws Exception {
        ProcessRecord current = recorded();
        if (current == null) return;
        ProcessHandle handle = ProcessHandle.of(current.pid()).orElse(null);
        if (handle != null && handle.isAlive()) {
            if (!owned(handle, current)) throw new ApiException(409, "NODERED_PROCESS_OWNERSHIP_UNKNOWN", "无法证明进程归属，不会结束其他Node进程");
            boolean graceful = false;
            if (control != null) {
                try { control("stop", true, null); graceful = true; }
                catch (Exception failure) { LOG.warn("Node-RED正常停止请求失败 instanceId={}", current.instanceId()); }
            }
            List<ProcessHandle> descendants = handle.descendants().toList();
            try { handle.onExit().get(graceful ? 12 : 1, TimeUnit.SECONDS); }
            catch (TimeoutException timeout) {
                note("正常停机未在期限内完成，终止受管进程树；需核对流程执行结果");
                for (ProcessHandle child : descendants) child.destroy();
                handle.destroy();
                try { handle.onExit().get(3, TimeUnit.SECONDS); }
                catch (TimeoutException force) { for (ProcessHandle child : descendants) if (child.isAlive()) child.destroyForcibly(); handle.destroyForcibly(); handle.onExit().get(3, TimeUnit.SECONDS); }
            }
        }
        SecurePaths.checkAncestors(store.processRecord()); Files.deleteIfExists(store.processRecord());
        record = null; process = null; control = null; note("引擎已停止，已部署流程和凭据保留");
    }
    private void drain(InputStream input) {
        // 不保留用户Function/Debug可能输出的凭据，只记录固定宿主生命周期标志。
        try (input) {
            StringBuilder line = new StringBuilder(); int value;
            while ((value = input.read()) >= 0) {
                if (value == '\n') {
                    String text = line.toString();
                    if (text.startsWith("HOST_START_FAILED")) { portConflict = text.contains("EADDRINUSE"); note("宿主报告启动失败" + (portConflict ? "：端口占用" : "：组件或配置错误")); }
                    if (text.startsWith("HOST_STOP_FAILED")) note("宿主报告停止异常");
                    line.setLength(0);
                } else if (line.length() < 4096) line.append((char) value);
            }
        } catch (IOException error) { LOG.debug("Node-RED输出通道已关闭"); }
    }
    private void note(String message) {
        synchronized (logs) { if (logs.size() >= 200) logs.removeFirst(); logs.addLast(Instant.now() + " " + message); }
        LOG.info("Node-RED {}", message);
    }
    public List<String> logs() { synchronized (logs) { return List.copyOf(logs); } }
    @PreDestroy public void close() {
        try { stop(); } catch (Exception failure) { LOG.error("Node-RED关闭失败，需要核对受管进程", failure); }
    }
}
