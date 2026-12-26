package com.toolhelper.software;

import com.toolhelper.kylin.*;
import com.toolhelper.support.ApiException;
import java.time.Instant;
import java.util.*;

/** 固定只读探针，无用户输入、无 sudo。进程不可见不能推导为已停服。 */
public final class StationProbe {
    private StationProbe() {}
    public record Facts(String directory, String version, String receipt, String installationId, boolean writable, boolean executable,
                        List<String> missing, Map<String,String> ports, Long installedKiB, boolean serviceConflict) {}
    public record Report(String connectionId, String fingerprint, Instant checkedAt, Long availableKiB,
                         Map<String,String> items, Facts facts) {}
    static final String SCRIPT = """
            export LC_ALL=C PATH=/usr/sbin:/usr/bin:/sbin:/bin
            dir=/data/usershare/firestation
            safe_dir() { test -d "$1" && test -x "$1" && test "$(readlink -e -- "$1")" = "$1"; }
            if test -L /data || test -L /data/usershare || test -L "$dir"; then echo directory=link
            elif safe_dir "$dir"; then echo directory=present
            elif test -x /data/usershare && ! test -e "$dir"; then echo directory=absent
            else echo directory=unknown; fi
            if safe_dir "$dir" && test -f "$dir/VERSION" && ! test -L "$dir/VERSION" && test -r "$dir/VERSION"; then
              v=$(head -c 129 "$dir/VERSION")
              if [[ "$v" =~ ^[A-Za-z0-9._+-]{1,128}$ ]]; then echo "version=$v"; fi
            fi
            if safe_dir /data/usershare; then
              receipt=/data/usershare/.toolhelper-station.receipt
              if test -L "$receipt"; then echo receipt=invalid
              elif test -f "$receipt" && test -O "$receipt"; then
                read -r digest installation < <(head -c 128 "$receipt")
                if [[ "$installation" =~ ^[a-f0-9-]{36}$ ]]; then echo "installation=$installation"; fi
                if [[ "$digest" =~ ^[a-f0-9]{64}$ ]]; then echo "receipt=$digest"; else echo receipt=invalid; fi
              elif test -e "$receipt"; then echo receipt=invalid
              else echo receipt=none; fi
              df -Pk /data/usershare 2>/dev/null | awk 'NR==2 {print "free="$4}'
              if test -w /data/usershare; then echo writable=yes; else echo writable=no; fi
              if mount_opts=$(findmnt -n -T /data/usershare -o OPTIONS 2>/dev/null); then
                case ",$mount_opts," in *,noexec,*) echo noexec=yes;; *) echo noexec=no;; esac
              fi
            fi
            check_path() {
              local path="$dir/$2"
              if test -L "$path"; then echo "$1=link"
              elif safe_dir "$(dirname "$path")"; then
                if test -e "$path"; then echo "$1=present"; else echo "$1=absent"; fi
              fi
            }
            if safe_dir "$dir"; then
              size=$(timeout 8 du -skx --apparent-size "$dir" 2>/dev/null) && echo "installed=${size%%[[:space:]]*}"
              check_path database db/opengauss/data/single_node
              check_path application station/application.yml
              check_path client client/config.json
              check_path station station/firesys-station.jar
              check_path mqtt emqx/data
            fi
            for unit in opengauss StationServerService emqx toolhelper-emqx; do
              state=$(systemctl is-active "$unit.service" 2>/dev/null)
              enabled=$(systemctl is-enabled "$unit.service" 2>/dev/null)
              echo "$unit.state=$state"
              echo "$unit.enabled=$enabled"
            done
            if test -e /etc/init.d/StationServerService || test -e /etc/systemd/system/opengauss.service; then echo existing=yes; fi
            for dep in bash unzip sha256sum systemctl sudo ss tar flock xdg-user-dir; do
              if command -v "$dep" >/dev/null; then echo "$dep=yes"; else echo "$dep=no"; fi
            done
            pslist=$(ps -eo comm= 2>/dev/null) || pslist=
            for proc in station_client java beam.smp gaussdb; do
              if test -n "$pslist" && grep -Fxq "$proc" <<< "$pslist"; then echo "$proc=visible"; fi
            done
            if listeners=$(ss -H -lnt 2>/dev/null); then
              for p in 5432 1883 8088; do
                if awk '{print $4}' <<< "$listeners" | grep -Eq ":$p$"; then echo "$p=yes"; else echo "$p=no"; fi
              done
            fi
            echo complete=yes
            """;
    public static Report read(KylinModels.Connection c, KylinSshClient client) {
        var reply=client.run(SCRIPT,false,null,20,()->false);
        if (reply.exitCode()!=0) throw new ApiException(502,"SCAN_FAILED","主机检查未正常结束");
        return parse(c,KylinProbe.labels(reply.output()));
    }
    static Report parse(KylinModels.Connection c, Map<String,String> raw) {
        if (!"yes".equals(raw.get("complete"))) throw new ApiException(502,"SCAN_FAILED","主机报告不完整");
        Map<String,String> items=new LinkedHashMap<>();
        String directory=switch(raw.getOrDefault("directory","")) {
            case "link" -> "符号链接，需人工核对";
            case "present" -> "目录存在，归属待核对";
            case "absent" -> "目录不存在";
            default -> "无法判断";
        };
        String v=raw.getOrDefault("version","");
        items.put("安装目录", directory+(v.matches("[A-Za-z0-9._+-]{1,128}")?" · "+v:""));
        String space=raw.getOrDefault("free","");
        Long available=space.matches("[0-9]{1,16}")?Long.parseLong(space):null;
        items.put("数据盘可用",available!=null?available/1024+" MiB":"未知");
        var missing=new ArrayList<String>();
        for (String dep:List.of("bash","unzip","sha256sum","systemctl","sudo","ss","tar","flock","xdg-user-dir")) {
            if (!"yes".equals(raw.get(dep))) missing.add(dep);
            items.put(dep,switch(raw.getOrDefault(dep,"")) {
                case "yes" -> "已找到"; case "no" -> "未找到"; default -> "未知";
            });
        }
        for (String p:List.of("5432","1883","8088"))
            items.put("TCP "+p,switch(raw.getOrDefault(p,"")) {
                case "yes" -> "监听中，归属未核实"; case "no" -> "未见监听"; default -> "未知";
            });
        for (String name:List.of("station_client","java","beam.smp","gaussdb"))
            items.put(name,"visible".equals(raw.get(name))?"可见同名进程":"未确认");
        for (var entry:Map.of("database","数据库目录","application","站端配置","client","客户端配置",
                "station","站端程序","mqtt","EMQX 数据").entrySet()) {
            items.put(entry.getValue(),switch(raw.getOrDefault(entry.getKey(),"")) {
                case "present" -> "存在，归属待核实"; case "absent" -> "未找到";
                case "link" -> "符号链接"; default -> "无法判断";
            });
        }
        for (String unit:List.of("opengauss","StationServerService","emqx","toolhelper-emqx")) {
            String state=raw.getOrDefault(unit+".state","");
            String enabled=raw.getOrDefault(unit+".enabled","");
            items.put(unit+" 服务",Set.of("active","inactive","activating","deactivating","failed").contains(state)?state:"未知");
            items.put(unit+" 自启动",Set.of("enabled","disabled","masked","static").contains(enabled)?enabled:"未知");
        }
        items.put("共享目录写权限",switch(raw.getOrDefault("writable","")) {
            case "yes" -> "当前用户可写"; case "no" -> "当前用户不可写"; default -> "未知";
        });
        items.put("挂载限制",switch(raw.getOrDefault("noexec","")) {
            case "yes" -> "noexec，禁止执行"; case "no" -> "未发现 noexec"; default -> "未知";
        });
        var ports=new TreeMap<String,String>();
        for (String port:List.of("5432","1883","8088")) {
            String value=raw.getOrDefault(port,"");
            ports.put(port,Set.of("yes","no").contains(value)?value:"unknown");
        }
        String used=raw.getOrDefault("installed","");
        String receipt=raw.getOrDefault("receipt","invalid");
        String installation=raw.getOrDefault("installation","");
        var facts=new Facts(raw.getOrDefault("directory","unknown"),v,receipt,installation,
                "yes".equals(raw.get("writable")),"no".equals(raw.get("noexec")),List.copyOf(missing),
                Map.copyOf(ports),used.matches("[0-9]{1,13}")?Long.parseLong(used):null,"yes".equals(raw.get("existing")));
        items.put("安装回执",receipt.matches("[0-9a-f]{64}") && !installation.isBlank()?"待核对记录":"未发现有效回执");
        return new Report(c.connectionId(),c.fingerprint(),Instant.now(),available,Collections.unmodifiableMap(items),facts);
    }
}
