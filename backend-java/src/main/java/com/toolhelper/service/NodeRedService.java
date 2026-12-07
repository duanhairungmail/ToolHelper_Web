package com.toolhelper.service;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.nodered.*;
import com.toolhelper.plugin.electerm.PluginModels.TaskRecord;
import com.toolhelper.support.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class NodeRedService {
    public record Command(Integer port, Boolean confirmed, String expectedRevision, String expectedBuildId, String expectedInstanceId) {}
    private final NodeRedStore store;
    private final NodeRedProcess process;
    private final TaskCoordinator tasks;
    private final List<String> origins;
    private final NodeRedReleaseClient releases;
    public NodeRedService(NodeRedStore store, NodeRedProcess process, TaskCoordinator tasks,
            ToolHelperProperties properties, NodeRedReleaseClient releases, @Value("${server.port:18081}") int servicePort) {
        this.store = store; this.process = process; this.tasks = tasks; this.releases = releases;
        List<String> allowed = new ArrayList<>(properties.allowedOrigins());
        allowed.add("http://127.0.0.1:" + servicePort); allowed.add("http://localhost:" + servicePort);
        origins = List.copyOf(allowed);
    }
    public Map<String, Object> status() throws IOException {
        NodeRedStore.Installation installation = store.installed();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("supported", System.getProperty("os.name").startsWith("Windows") && Set.of("amd64", "x86_64").contains(System.getProperty("os.arch")));
        result.put("installed", installation != null); result.put("installation", installation);
        result.put("engine", process.state()); result.put("hasFlows", store.hasFlows());
        result.put("recoveryRequired", store.recoveryRequired()); result.put("dataDirectory", store.userDir().toString());
        result.put("snapshotDirectory", store.dataRoot().resolve("snapshots").toString());
        NodeRedProcess.ProcessRecord record = process.currentRecord();
        result.put("port", record == null ? null : record.port());
        result.put("instanceId", record == null ? null : record.instanceId());
        TaskRecord active = tasks.active();
        result.put("activeTask", active != null && active.pluginId().equals("nodered") ? active : null);
        return result;
    }
    public Map<String, Object> updateCheck() throws IOException, InterruptedException {
        NodeRedStore.Release release = releases.release();
        NodeRedStore.Installation installed = store.installed();
        return Map.of("release", release, "available", installed != null && !installed.release().buildId().equals(release.buildId()), "source", "NPM_REGISTRY");
    }
    public List<String> logs() { return process.logs(); }
    public Object httpCredentials(boolean confirmed) throws IOException {
        if (!confirmed) throw new ApiException(400, "NODERED_CONFIRMATION_REQUIRED", "请明确请求查看HTTP调用密钥");
        return Map.of("flowKey", store.secrets().get("flowKey"));
    }
    public Object session(String parentOrigin) throws Exception {
        requireOrigin(parentOrigin); return process.editorSession(parentOrigin);
    }
    private void requireOrigin(String origin) {
        if (origin == null || !origins.contains(origin)) throw new ApiException(403, "NODERED_ORIGIN_REJECTED", "工作台来源不在本机白名单中");
        URI uri = URI.create(origin);
        if (!"http".equals(uri.getScheme()) || !Set.of("localhost", "127.0.0.1").contains(uri.getHost()))
            throw new ApiException(403, "NODERED_ORIGIN_REJECTED", "首版本机工作台仅支持HTTP回环来源");
    }
    public synchronized TaskRecord command(String action, Command command, String key) throws Exception {
        if (command == null) throw new ApiException(400, "NODERED_COMMAND_REQUIRED", "缺少操作参数");
        String fingerprint = action + ":" + command;
        TaskRecord replay = tasks.replay("nodered", key, fingerprint); if (replay != null) return replay;
        store.requireHealthy();
        if (!Set.of("prepare", "stop", "update", "remove-environment", "open-directory").contains(action))
            throw new ApiException(404, "NODERED_ACTION_UNKNOWN", "不支持的引擎操作");
        if (!System.getProperty("os.name").startsWith("Windows") || !Set.of("amd64", "x86_64").contains(System.getProperty("os.arch")))
            throw new ApiException(409, "NODERED_PLATFORM_UNSUPPORTED", "首版独立运行环境仅支持Windows x64");
        if (command.port() != null && (command.port() < 1024 || command.port() > 65535)) throw new ApiException(400, "NODERED_PORT_INVALID", "端口范围为1024～65535");
        NodeRedStore.Installation current = store.installed();
        boolean running = process.state().equals("RUNNING");
        if (action.equals("prepare") && !running && store.hasFlows() && !Boolean.TRUE.equals(command.confirmed()))
            throw new ApiException(409, "NODERED_FLOW_START_CONFIRMATION", "启动将恢复全部已部署流程，请确认后继续");
        if (Set.of("stop", "update", "remove-environment").contains(action) && !Boolean.TRUE.equals(command.confirmed()))
            throw new ApiException(409, "NODERED_CONFIRMATION_REQUIRED", "请确认此操作对全部流程的影响");
        if (action.equals("stop")) {
            NodeRedProcess.ProcessRecord record = process.currentRecord();
            // 停止绑定用户刚确认的实例，防止旧页面结束之后启动的新引擎。
            if (record != null && !record.instanceId().equals(command.expectedInstanceId()))
                throw new ApiException(409, "NODERED_INSTANCE_CHANGED", "引擎实例已变化，请刷新状态后重新确认停止");
        }
        if (Set.of("update", "remove-environment").contains(action)) {
            process.requireStopped();
            if (current == null || !current.revision().equals(command.expectedRevision())) throw new ApiException(409, "NODERED_INSTALL_CHANGED", "安装状态已变化，请刷新后操作");
        }
        NodeRedStore.Release release = action.equals("update") || (action.equals("prepare") && current == null) ? releases.release() : null;
        if (action.equals("update") && !release.buildId().equals(command.expectedBuildId())) throw new ApiException(409, "NODERED_RELEASE_CHANGED", "候选组件已变化，请重新检查更新");
        TaskRecord task = tasks.claim("nodered", action.toUpperCase(Locale.ROOT), key, fingerprint);
        tasks.submit(task.taskId(), () -> {
            switch (action) {
                case "prepare" -> {
                    if (store.installed() == null) {
                        process.requireStopped();
                        tasks.progress(task.taskId(), "DOWNLOADING", 0, null, "正在从 Node.js 官方站点及 npm 官方源准备 Node-RED");
                        NodeRedStore.Release prepared = releases.ensureArchive(release, (done, total) -> tasks.progress(task.taskId(), "DOWNLOADING", done, total, "正在安装并校验官方运行组件"));
                        tasks.progress(task.taskId(), "INSTALLING", prepared.size(), prepared.size(), "官方组件校验通过，正在安全安装");
                        store.install(prepared, task.taskId(), false);
                    }
                    tasks.progress(task.taskId(), "STARTING", 0, null, "正在启动引擎并验证实例握手");
                    process.start(command.port(), origins);
                }
                case "stop" -> { tasks.progress(task.taskId(), "STOPPING", 0, null, "正在结束全部流程并停止引擎"); process.stop(); }
                case "update" -> {
                    process.requireStopped();
                    tasks.progress(task.taskId(), "DOWNLOADING", 0, null, "正在从 npm 官方源获取 Node-RED 更新");
                    NodeRedStore.Release prepared = releases.ensureArchive(release, (done, total) -> tasks.progress(task.taskId(), "DOWNLOADING", done, total, "正在安装并校验官方更新"));
                    tasks.progress(task.taskId(), "SNAPSHOT_AND_UPDATE", prepared.size(), prepared.size(), "校验通过，完整快照后切换环境");
                    store.install(prepared, task.taskId(), true);
                }
                case "remove-environment" -> {
                    process.requireStopped();
                    tasks.progress(task.taskId(), "SNAPSHOT_AND_REMOVE", 0, null, "完整快照后移除环境，保留流程与凭据");
                    store.remove(task.taskId());
                }
                case "open-directory" -> {
                    SecurePaths.createDirectories(store.userDir());
                    Path explorer = Path.of(System.getenv("SystemRoot"), "explorer.exe");
                    new ProcessBuilder(explorer.toString(), store.userDir().toString()).start();
                }
                default -> throw new IllegalStateException("未知操作");
            }
            return Map.of("engine", process.state(), "message", action.equals("update") ? "更新完成，引擎保持停止" : "操作完成");
        });
        return task;
    }
    public TaskRecord task(String id) {
        TaskRecord task = tasks.get(id);
        if (!task.pluginId().equals("nodered")) throw new ApiException(404, "TASK_NOT_FOUND", "任务不属于编排环境");
        return task;
    }
}
