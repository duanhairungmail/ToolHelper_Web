package com.toolhelper.software;

import com.toolhelper.kylin.KylinFiles;
import com.toolhelper.kylin.KylinModels.Connection;
import com.toolhelper.kylin.KylinSshClient;
import com.toolhelper.service.SoftwareService.Options;
import com.toolhelper.support.ApiException;
import java.io.*;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.function.*;
import tools.jackson.databind.json.JsonMapper;
import static com.toolhelper.kylin.KylinSshClient.quote;

/** 审核文件在管理端独立固定。浏览器只能确认计划，不能传入路径、脚本或命令。 */
public final class StationDeployment {
    public record Approval(String fingerprint,String username,String version,String packageSha256,
                           String adapterSha256,Set<String> operations,long reserveMiB,String dedicatedHost,
                           Boolean allowAllInstallOptions) {}
    public record Plan(String id,Instant expires,Connection host,Options options,StationProbe.Report report,
                       long minimumBytes,String digest,long size,Approval approval) {
        public boolean install() { return options.operation().equals("install"); }
    }
    public record Confirmation(String planId,Boolean confirmed,Boolean rootPrepared,String targetIp,Boolean irreversible) {}
    private final Path root;
    private final String pin;
    private final JsonMapper json;
    private final Map<String,Plan> plans=new LinkedHashMap<>();

    public StationDeployment(Path root,String pin,JsonMapper json) {
        this.root=root;
        this.pin=pin;
        this.json=json;
    }
    public boolean configured() { return read()!=null; }
    private Approval read() {
        if (pin.isBlank()) return null;
        try {
            byte[] file=KylinFiles.read(root.resolve("deployment.json"),16384);
            if (!KylinFiles.hash(file).equalsIgnoreCase(pin)) return null;
            var a=json.readValue(file,Approval.class);
            if (a.operations()==null || a.operations().isEmpty() || !Set.of("install","keep","backup","purge","root-password").containsAll(a.operations())
                    || a.reserveMiB()<=0 || a.reserveMiB()>100000000 || !a.packageSha256().matches("[a-f0-9]{64}")
                    || !a.adapterSha256().matches("[a-f0-9]{64}") || !a.version().matches("[A-Za-z0-9._+-]{1,128}")) return null;
            var script=new String(adapter(a),java.nio.charset.StandardCharsets.UTF_8);
            if (a.operations().contains("install") && (!script.contains("\npermissions)\n") || !script.contains("\nconfigure)\n"))) return null;
            return a;
        } catch (IOException | RuntimeException invalid) { return null; }
    }
    private byte[] adapter(Approval a) throws IOException {
        var bytes=KylinFiles.read(root.resolve("adapters/station.sh"),262144);
        if (bytes.length==0 || !KylinFiles.hash(bytes).equals(a.adapterSha256())) throw new IOException("Adapter mismatch");
        return bytes;
    }
    public Approval approval() { return read(); }
    record Receipt(String id,String host,int port,String fingerprint,String username,String digest,String version) {}
    private Receipt receipt(String id,Connection host,String digest,String version) {
        return new Receipt(id,host.host(),host.port(),host.fingerprint(),host.username(),digest,version);
    }
    private boolean managed(Plan plan,StationProbe.Facts f) {
        String id=f.installationId();
        if (!id.matches("[a-f0-9-]{36}")) return false;
        try {
            var path=root.resolve("receipts").resolve(id+".json");
            var saved=json.readValue(KylinFiles.read(path,4096),Receipt.class);
            return receipt(id,plan.host(),plan.digest(),f.version()).equals(saved)
                    && java.nio.file.Files.notExists(path.resolveSibling(id+".removed"));
        } catch (IOException | RuntimeException ex) { return false; }
    }
    public List<String> blockers(Plan plan, StationProbe.Report report, long stagedBytes) {
        var issues=new ArrayList<String>();
        var c=plan.host();
        var f=report.facts();
        var a=plan.approval();
        if (!report.connectionId().equals(c.connectionId()) || !report.fingerprint().equals(c.fingerprint()))
            issues.add("SSH 连接或主机指纹已变化");
        if (!"x86_64".equals(c.system().get("arch")) || !"kylin".equalsIgnoreCase(c.system().get("os")))
            issues.add("目标不是麒麟 x86_64");
        if (!c.system().getOrDefault("uid","").matches("[1-9][0-9]*")) issues.add("请使用已核实的普通用户连接");
        if (!f.executable()) issues.add("共享目录挂载执行权限未通过检查");
        if (!f.writable()) issues.add("共享目录未确认可写");
        if (!f.missing().isEmpty()) issues.add("缺少命令或不可见："+String.join("、",f.missing()));
        long need=plan.minimumBytes()-stagedBytes;
        if (plan.install()) {
            if (!"absent".equals(f.directory())) issues.add("安装目录已存在或无法确认为空，禁止覆盖安装");
            if (!"none".equals(f.receipt()) || f.serviceConflict()) issues.add("发现安装回执或服务残留，请先核实归属");
        } else {
            if (!"present".equals(f.directory())) issues.add("未确认安装目录，不能执行卸载");
            if (!f.receipt().matches("[a-f0-9]{64}") || !f.receipt().equals(plan.digest()) || !managed(plan,f))
                issues.add("缺少匹配的受管安装回执，不能自动停服或清理");
            if ("backup".equals(plan.options().mode())) {
                if (f.installedKiB()==null) issues.add("无法核算完整备份和恢复验证所需空间");
                else need=2*f.installedKiB()*1024;
            }
        }
        f.ports().forEach((port,status)->{
            if ("unknown".equals(status)) issues.add("无法核实 TCP "+port+" 监听状态");
            else if (plan.install() && !"no".equals(status)) issues.add("TCP "+port+" 已占用，不能开始安装");
        });
        if (a==null) issues.add("未加载有效的主机部署授权或已审核脚本，当前仅可预览");
        else {
            if (a.dedicatedHost()!=null) {
                var o=plan.options();
                if (!c.host().equals(a.dedicatedHost()) || c.port()!=22) issues.add("与已验收的独占测试机地址不符");
                if (plan.install() && !Boolean.TRUE.equals(a.allowAllInstallOptions())
                        && (!"smoke".equals(o.system()) || o.meter() || o.cable() || o.hangzhou()
                        || (o.uploadServerType()!=null && !o.uploadServerType().isEmpty())))
                    issues.add("此机仅验收极早期系统基础安装，请取消扩展模块及上传平台");
            }
            need+=a.reserveMiB()*1048576L;
            if (!c.fingerprint().equals(a.fingerprint()) || !c.username().equals(a.username()))
                issues.add("主机指纹或执行用户未获授权");
            if (!a.operations().contains(plan.install()?"install":plan.options().mode())) issues.add("当前操作未在审核范围内");
            if (!a.packageSha256().equals(plan.digest()) || (!plan.install() && !a.version().equals(f.version())))
                issues.add("软件版本或包摘要与授权不符");
        }
        if (report.availableKiB()==null || report.availableKiB()<(need+1023)/1024)
            issues.add("数据盘可用空间不足或未知");
        if (!plan.install() && !"keep".equals(plan.options().mode()) && !c.host().matches("[0-9]+(\\.[0-9]+){3}"))
            issues.add("涉及移除原件，请用目标 IPv4 地址连接并复核");
        return issues;
    }
    public synchronized void save(Plan plan) {
        plans.clear();
        plans.put(plan.id(),plan);
    }
    public synchronized Plan consume(Confirmation input,boolean installation) {
        Plan plan=plans.get(input.planId());
        if (plan==null || plan.install()!=installation || !plan.expires().isAfter(Instant.now()))
            throw new ApiException(409,"PLAN_EXPIRED","计划不存在、已使用或过期，请重新预览");
        if (!Boolean.TRUE.equals(input.confirmed()) || (installation && !Boolean.TRUE.equals(input.rootPrepared()))
                || (!installation && !"keep".equals(plan.options().mode()) && !plan.host().host().equals(input.targetIp()))
                || ("purge".equals(plan.options().mode()) && !Boolean.TRUE.equals(input.irreversible())))
            throw new ApiException(400,"CONFIRMATION_REQUIRED","请核对现场准备、目标主机及数据影响");
        plans.remove(plan.id());
        return plan;
    }
    private static void ensure(boolean pass,String message) {
        if (!pass) throw new ApiException(409,"DEPLOYMENT_BLOCKED",message);
    }
    private void recheck(Plan plan,Connection c,KylinSshClient ssh,long staged) {
        if (staged==0) ensure(plan.expires().isAfter(Instant.now()),"计划已过期，请重新预览");
        ensure(plan.host().connectionId().equals(c.connectionId()) && plan.host().fingerprint().equals(c.fingerprint())
                && plan.host().username().equals(c.username()) && plan.approval().equals(read()),"目标或授权已变化");
        var report=StationProbe.read(c,ssh);
        var issues=blockers(plan,report,staged);
        ensure(issues.isEmpty(),String.join("；",issues));
        var old=plan.report().facts();
        var now=report.facts();
        ensure(old.version().equals(now.version()) && old.ports().equals(now.ports())
                && old.receipt().equals(now.receipt()) && old.installationId().equals(now.installationId()),"主机状态已变化，请重新预览");
    }
    private static void command(KylinSshClient ssh,String command,int seconds,String error) {
        var reply=ssh.run(command,false,null,seconds,()->false);
        ensure(reply.exitCode()==0,error);
    }
    public void execute(Plan plan,Connection c,KylinSshClient ssh,InputStream input,String id,String sudo,
                        BooleanSupplier cancel,Consumer<String> stage,LongConsumer progress,Runnable changing) {
        recheck(plan,c,ssh,0);
        var a=plan.approval();
        String work="/data/usershare/.toolhelper-"+UUID.fromString(id);
        String base="set -eu; umask 077; cd -- "+work+"; ";
        var o=plan.options();
        String args=" "+quote(plan.digest())+" "+quote(a.version())+" "+quote(plan.install()?o.system():o.mode())
                +" "+(o.meter()?1:0)+" "+(o.cable()?1:0)+" "+(o.hangzhou()?1:0)+" "+quote(Objects.requireNonNullElse(o.uploadServerType(),""))
                +" "+quote(plan.install()?id:plan.report().facts().installationId());
        String invoke=base+"echo '"+a.adapterSha256()+"  station.sh' | sha256sum -c --status -; "
                +"exec flock -n /data/usershare /bin/bash ./station.sh ";
        stage.accept("准备专用工作目录");
        command(ssh,"umask 077; mkdir -m 700 -- "+work,20,"创建专用工作目录失败");
        boolean uncertain=false;
        try {
            ssh.upload(work+"/station.sh",adapter(a),cancel);
            if (plan.install()) {
                stage.accept("传输安装包");
                ssh.uploadPackage(work+"/package.zip",input,plan.size(),cancel,progress);
                stage.accept("核对远端安装包摘要");
                command(ssh,base+"echo '"+plan.digest()+"  package.zip' | sha256sum -c --status -",600,"远端安装包摘要不匹配");
            }
            recheck(plan,c,ssh,plan.size());
            var phases=new LinkedHashMap<String,String>();
            phases.put("check","核实权限、服务与目录归属");
            if (plan.install()) {
                phases.put("extract","解压安装包并核对新目录");
                phases.put("permissions","设置目录可执行权限：chmod +x -R /data/usershare/firestation");
                phases.put("configure","生成安装配置并准备数据库文件");
                phases.put("install","安装数据库、消息服务和站端");
                phases.put("verify","验证服务并生成回执");
            } else {
                phases.put("stop","停止业务写入和受管服务");
                phases.put("stopped","复核进程与端口");
                if ("backup".equals(o.mode())) {
                    phases.put("backup","创建独立冷备份");
                    phases.put("restore_check","检查备份摘要与隔离恢复结果");
                }
                phases.put("uninstall","停服复查与卸载");
                phases.put("removed","核对移除与保留范围");
            }
            for (var step:phases.entrySet()) {
                stage.accept(step.getValue());
                if (step.getKey().equals("extract") || step.getKey().equals("stop")) changing.run();
                String phase=step.getKey();
                String script=invoke+phase+args+(a.dedicatedHost()==null?" isolated":" dedicated")+" 3>&1 >/dev/null 2>&1";
                var reply=sudo==null ? ssh.run(script,false,null,1800,()->false)
                        : ssh.runWithInput(script,false,sudo,1800,()->false);
                String location=reply.output().strip();
                if (location.matches("line=[0-9]{1,5}")) location="，"+location;
                else location="";
                ensure(reply.exitCode()==0,step.getValue()+"失败（退出码 "+reply.exitCode()+location+"）");
                ensure(reply.output().strip().equals("ok:"+phase),step.getValue()+"缺少完成回执，停止后续步骤");
                if ("backup".equals(phase) || ("uninstall".equals(phase) && "keep".equals(o.mode())))
                    stage.accept("保留位置 /data/usershare/backup-"+id);
            }
            var after=StationProbe.read(c,ssh).facts();
            ensure(after.ports().values().stream().allMatch(v->v.equals(plan.install()?"yes":"no"))
                    && (plan.install()?after.receipt().equals(plan.digest()) && after.version().equals(a.version()) && id.equals(after.installationId())
                    : "none".equals(after.receipt()) && "absent".equals(after.directory())),"独立复查未通过，需人工核对");
            Path ledger=root.resolve("receipts");
            try {
                if (plan.install()) KylinFiles.writeNew(ledger.resolve(id+".json"),
                        json.writeValueAsBytes(receipt(id,c,plan.digest(),a.version())));
                else KylinFiles.writeNew(ledger.resolve(plan.report().facts().installationId()+".removed"),
                        json.writeValueAsBytes(Map.of("task",id,"mode",o.mode(),"time",Instant.now().toString())));
            } catch (IOException ex) {
                throw new ApiException(500,"RECEIPT_FAILED","远端已变更，本机回执保存失败，需人工复查");
            }
        } catch (IOException ex) {
            throw new ApiException(409,"ADAPTER_UNAVAILABLE","适配脚本读取失败");
        } catch (ApiException ex) {
            uncertain=ex.code().startsWith("SSH_");
            throw ex;
        } finally {
            if (!uncertain) command(ssh,base+"rm -f -- package.zip station.sh extracted.id; rmdir -- "+work,30,"工作目录未清空，请核对任务 "+id);
        }
    }
}
