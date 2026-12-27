package com.toolhelper.kylin;

import com.toolhelper.support.ApiException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** 只重启由 systemd 管理、且与固定数据目录匹配的运行实例。 */
final class KylinOpenGaussRestart {
    private KylinOpenGaussRestart() {}

    // 仅服务名相同不足以确认目标，主进程必须与数据目录 PID 文件和安装目录中的程序一致。
    static final String STATUS = """
            set -eu
            systemctl is-active --quiet opengauss.service
            pid=$(systemctl show -p MainPID --value opengauss.service)
            [[ "$pid" =~ ^[1-9][0-9]*$ ]]
            cd '%s'
            test ! -L postmaster.pid
            test -f postmaster.pid
            read -r dbpid < postmaster.pid
            test "$pid" = "$dbpid"
            test "$(readlink -f "/proc/$pid/cwd")" = "$PWD"
            test "$(readlink -f "/proc/$pid/exe")" = '%s/bin/gaussdb'
            echo "pid=$pid"
            if systemctl is-active --quiet StationServerService.service; then echo station=active; else echo station=inactive; fi
            """.formatted(KylinPolicyCatalog.DATABASE, KylinPolicyCatalog.OPENGAUSS_HOME);

    static Map<String, String> snapshot(KylinSshClient ssh, boolean sudo, String password,
            BooleanSupplier cancelled, Map<String, String> files) {
        var reply = ssh.run(STATUS, sudo, password, 30, cancelled);
        var status = KylinProbe.labels(reply.output());
        String pid = status.getOrDefault("pid", "");
        String station = status.getOrDefault("station", "");
        if (reply.exitCode() != 0 || !pid.matches("[1-9][0-9]{0,9}") || !station.matches("active|inactive"))
            throw new ApiException(409, "OPENGAUSS_INSTANCE_UNVERIFIED",
                    "无法确认 opengauss.service 正在运行且对应指定实例，请核对服务状态和数据目录 " + KylinPolicyCatalog.DATABASE);
        var result = new LinkedHashMap<>(files);
        result.put("pid", pid);
        result.put("station", station);
        return result;
    }

    static void execute(KylinSshClient ssh, boolean sudo, KylinPlanService.Prepared plan, String password,
            BooleanSupplier cancelled, Consumer<String> step, Runnable mutationStarted) {
        step.accept("PRECHECK");
        var files = KylinProbe.state(ssh, plan.paths(), plan.units(), sudo, password, cancelled);
        var before = snapshot(ssh, sudo, password, cancelled, files);
        if (!before.equals(plan.before()))
            throw new ApiException(409, "KYLIN_PLAN_STALE", "配置文件或服务状态已变化，请重新预览重启操作");
        if (cancelled.getAsBoolean()) throw new ApiException(409, "CANCELLED", "重启前已取消");
        step.accept("RESTARTING");
        mutationStarted.run();
        var reply = ssh.run("systemctl restart opengauss.service\n", sudo, password, 180, cancelled);
        if (reply.exitCode() != 0)
            throw new ApiException(409, "OPENGAUSS_RESTART_FAILED",
                    "重启 opengauss.service 失败（退出码 " + reply.exitCode() + "），请检查数据库配置、服务状态和日志");
        step.accept("VERIFYING");
        var after = snapshot(ssh, sudo, password, cancelled, Map.of());
        if (before.get("pid").equals(after.get("pid")))
            throw new ApiException(409, "OPENGAUSS_RESTART_UNVERIFIED", "数据库主进程未变化，无法确认重启成功");
        if ("active".equals(before.get("station")) && !"active".equals(after.get("station")))
            throw new ApiException(409, "OPENGAUSS_STATION_INACTIVE",
                    "数据库已重启，原先运行的站端服务 StationServerService 未恢复运行，请检查站端服务");
    }
}
