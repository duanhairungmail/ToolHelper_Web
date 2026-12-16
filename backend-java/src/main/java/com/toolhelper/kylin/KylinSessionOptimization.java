package com.toolhelper.kylin;

import com.toolhelper.support.ApiException;
import java.util.*;
import static com.toolhelper.kylin.KylinSshClient.quote;

/** 原桌面项目的固定会话入口；原文件和禁用文件一起纳入备份，恢复不猜测原权限。 */
final class KylinSessionOptimization {
    private KylinSessionOptimization() {}
    static final List<String> BINARIES = List.of(
        "/usr/bin/ukui-bluetooth", "/usr/bin/kylin-activation", "/usr/bin/kylin-activation-renewalcheck",
        "/usr/bin/kylin-activation-prompt", "/usr/sbin/activation-daemon", "/usr/bin/OfflineUpgradeNotification",
        "/usr/bin/kylin-background-upgrade", "/usr/bin/kylin-printer-applet", "/usr/bin/kpr-backend",
        "/usr/bin/kylin-process-manager", "/usr/bin/ukui-search-service", "/usr/bin/ukui-search-app-data-service",
        "/usr/bin/ukui-search-service-dir-manager", "/usr/bin/ukui-search-systemdbus");
    static final List<String> ENTRIES = entries();
    static final List<String> PATTERNS = List.of(
        "^/usr/bin/[u]kui-bluetooth", "^/usr/bin/[k]ylin-activation", "^/usr/sbin/[a]ctivation-daemon",
        "^/usr/bin/python3 /usr/share/[k]ylin-system-updater", "^[k]conf2", "^/usr/bin/[O]fflineUpgradeNotification",
        "^/usr/bin/[k]ylin-background-upgrade", "^/usr/bin/python3 /usr/share/[s]ystem-config-printer",
        "^/usr/bin/[k]ylin-printer-applet", "^/usr/bin/[k]pr-backend", "^/usr/bin/[k]ylin-process-manager", "^/usr/bin/[u]kui-search");
    private static List<String> entries() {
        var result = new ArrayList<String>();
        for (String name : List.of("ukui-bluetooth", "kylin-activation-autostart", "kylin-activation-prompt-autostart",
                "kylin-activation-check-deactivate", "kylin-activation-volume", "print-applet", "kylin-printer-applet",
                "kylin-process-manager", "ukui-search", "ukui-search-service", "ukui-search-app-data-service",
                "ukui-search-service-dir-manager", "UpgradeMountFailedNotify", "kylin-background-upgrade",
                "kylin-updatefinish-notify1", "kylin-updateresult-notify", "kylin-updateresult-notify-2303",
                "kpct-updatefinish-notify", "kylin-reboot-installnotify", "kylin-stepinstall-notify"))
            result.add("/etc/xdg/autostart/" + name + ".desktop");
        for (String name : List.of("com.kylin.UpgradeStrategies", "org.kylin.KprBackend", "com.ukui.search.qt.systemdbus"))
            result.add("/usr/share/dbus-1/system-services/" + name + ".service");
        return List.copyOf(result);
    }
    static List<String> paths() {
        var paths = new ArrayList<>(BINARIES);
        for (String entry : ENTRIES) { paths.add(entry); paths.add(entry + ".disabled"); }
        return List.copyOf(paths);
    }
    static String value(Map<String, String> state, List<String> paths, String path) {
        return state.get("file." + paths.indexOf(path));
    }
    static void validate(Map<String, String> state, List<String> paths) {
        for (String entry : ENTRIES) if (!value(state, paths, entry).equals("MISSING")
                && !value(state, paths, entry + ".disabled").equals("MISSING"))
            throw new ApiException(409, "KYLIN_AUTOSTART_CONFLICT", "自启动原文件和.disabled文件同时存在，未覆盖，请先核对：" + entry);
    }
    static boolean compliant(Map<String, String> state, List<String> paths) {
        for (String entry : ENTRIES) if (!value(state, paths, entry).equals("MISSING")) return false;
        return true;
    }
    static boolean processesRunning(KylinSshClient ssh, boolean sudo, String password) {
        var script = new StringBuilder("set -eu\nrunning=no\n");
        for (String pattern : PATTERNS) script.append("if pgrep -f -- ").append(quote(pattern))
            .append(" >/dev/null; then running=yes; else rc=$?; test \"$rc\" = 1; fi\n");
        script.append("printf '%s' \"$running\"\n");
        var reply = ssh.run(script.toString(), sudo, password, 30, () -> false);
        if (reply.exitCode() != 0 || !Set.of("yes", "no").contains(reply.output().trim()))
            throw new ApiException(502, "KYLIN_SESSION_PROBE_FAILED", "无法确认会话残留进程状态，请核对目标pgrep及权限");
        return reply.output().trim().equals("yes");
    }
    static String disable(Map<String, String> before, List<String> paths) {
        var script = new StringBuilder();
        for (String entry : ENTRIES) if (!value(before, paths, entry).equals("MISSING"))
            script.append("test ! -e ").append(quote(entry + ".disabled")).append("\nmv -- ")
                .append(quote(entry)).append(' ').append(quote(entry + ".disabled")).append('\n');
        // 只结束原项目列出的固定进程；非“未找到”错误必须向上传递，等待TERM生效后再判断。
        for (String pattern : PATTERNS) script.append("if pkill -f -- ").append(quote(pattern))
            .append("; then :; else rc=$?; test \"$rc\" = 1; fi\n")
            .append("for attempt in 1 2 3 4 5; do\nif pgrep -f -- ").append(quote(pattern))
            .append(" >/dev/null; then sleep 1; else rc=$?; test \"$rc\" = 1; break; fi\ndone\n")
            .append("if pgrep -f -- ").append(quote(pattern)).append(" >/dev/null; then exit 1; else rc=$?; test \"$rc\" = 1; fi\n");
        return script.toString();
    }
    static void verify(Map<String, String> before, Map<String, String> after, List<String> paths) {
        for (String entry : ENTRIES) {
            String original = value(before, paths, entry);
            String expected = original.equals("MISSING") ? value(before, paths, entry + ".disabled") : original;
            if (!value(after, paths, entry).equals("MISSING") || !value(after, paths, entry + ".disabled").equals(expected))
                throw new ApiException(409, "KYLIN_OPTIMIZATION_VERIFY_FAILED", "会话自启动入口禁用后内容或属性不符合预期");
        }
    }
}
