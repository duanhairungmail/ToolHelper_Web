package com.toolhelper.service;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.kylin.KylinFiles;
import com.toolhelper.software.PackageInspector;
import com.toolhelper.software.StationProbe;
import com.toolhelper.software.RootPassword;
import com.toolhelper.software.StationDeployment;
import com.toolhelper.software.StationDeployment.Plan;
import com.toolhelper.software.StationDeployment.Confirmation;
import java.nio.channels.Channels;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import com.toolhelper.support.ApiException;
import jakarta.annotation.PreDestroy;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class SoftwareService {
    public record PackageFile(String id,String name,long size) {}
    public record Reference(String version,String sha256,String install,String uninstall) {}
    public record Catalog(int revision,List<Reference> entries) {}
    public record Inspection(String id,String name,Instant started,String status,List<String> logs,
                             PackageInspector.Result result,String match,String operation,long transferred,long size) {}
    public record Options(String operation,String inspectionId,String system,boolean meter,boolean cable,
                          boolean hangzhou,String uploadServerType,String mode,String connectionId) {}
    public record Preview(Options options,String target,List<String> blockers,boolean executable,
                          Map<String,String> parameters,long minimumBytes,String protection,boolean recheckIp,String planId,Instant expiresAt,StationProbe.Report report) {}
    private final StationDeployment deployment;
    private final RootPassword passwords=new RootPassword();
    private boolean changingPassword;
    public RootPassword.Ticket preparePassword(String connectionId) {
        var host=kylin.connection();
        if (host==null || !host.connected() || !host.connectionId().equals(connectionId))
            throw new ApiException(409,"SSH_DISCONNECTED","请先连接目标主机");
        var report=scan(connectionId);
        if (!host.fingerprint().equals(report.fingerprint()) || report.facts().missing().contains("sudo"))
            throw new ApiException(409,"PASSWORD_CHECK_FAILED","主机指纹或 sudo 环境检查未通过");
        return passwords.prepare(host,deployment.approval());
    }
    public void changePassword(RootPassword.Change change) {
        synchronized (this) {
            if (changingPassword || running!=null) throw new ApiException(409,"SOFTWARE_BUSY","当前有任务正在执行");
            changingPassword=true;
        }
        try {
            kylin.withStation(change.connectionId(),(host,ssh)->{
                passwords.consume(change,host,deployment.approval());
                RootPassword.execute(ssh,change);
            });
        } finally {
            synchronized (this) { changingPassword=false; }
        }
    }
    public boolean configured() { return deployment.configured(); }
    public StationProbe.Report scan(String connectionId) {
        return kylin.inspectStation(connectionId);
    }
    private final Path directory;
    private final Path spool;
    private static final long MAX_UPLOAD = 2L << 30;
    private final Catalog catalog;
    private final KylinOpsService kylin;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("software-inspect").factory());
    private final Map<String,Inspection> history=new LinkedHashMap<>();
    private final Map<String,String> sourceIds=new HashMap<>();
    private String running;
    private volatile boolean cancelled;

    public SoftwareService(ToolHelperProperties properties, JsonMapper json, KylinOpsService kylin,
            @Value("${toolhelper.software.package-dir:}") String packageDir,
            @Value("${toolhelper.software.catalog-sha256:}") String pinned,
            @Value("${toolhelper.software.approval-sha256:}") String approval) throws IOException {
        deployment=new StationDeployment(properties.root().resolve("software"),approval,json);
        this.kylin=kylin;
        spool=properties.root().resolve("software/incoming");
        directory=packageDir.isBlank()?properties.root().resolve("software/packages"):Path.of(packageDir).toAbsolutePath().normalize();
        if (pinned.isBlank()) {
            try (var in=SoftwareService.class.getResourceAsStream("/software/reference.json")) {
                catalog=json.readValue(in,Catalog.class);
            }
        } else {
            byte[] bytes=KylinFiles.read(properties.root().resolve("software/catalogs/reference.json"),262144);
            if (!KylinFiles.hash(bytes).equalsIgnoreCase(pinned)) throw new IOException("参考清单摘要不符");
            catalog=json.readValue(bytes,Catalog.class);
        }
        var seen=new HashSet<String>();
        if (catalog.revision()<1 || catalog.entries()==null) throw new IOException("无效的参考清单");
        for (var row:catalog.entries()) {
            if (row.version()==null || !row.version().matches("[A-Za-z0-9._+-]{1,128}") || !seen.add(row.sha256()))
                throw new IOException("清单版本格式错误或记录冲突");
            for (String digest:Arrays.asList(row.sha256(),row.install(),row.uninstall()))
                if (digest==null || !digest.matches("[a-f0-9]{64}")) throw new IOException("无效的参考摘要");
        }
    }
    public Catalog catalog() { return catalog; }
    public String directory() { return directory.toString(); }
    private PackageFile identify(Path p) throws IOException {
        var attr=Files.readAttributes(p,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if (!attr.isRegularFile() || attr.isOther() || attr.isSymbolicLink()) return null;
        var key=p.getFileName()+"|"+attr.fileKey()+"|"+attr.lastModifiedTime()+"|"+attr.size();
        return new PackageFile(KylinFiles.hash(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)),p.getFileName().toString(),attr.size());
    }
    public List<PackageFile> packages() {
        try {
            if (Files.notExists(directory)) return List.of();
            if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))
                throw new IOException();
            var result=new ArrayList<PackageFile>();
            try (var paths=Files.newDirectoryStream(directory,p->p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))) {
                for (var path:paths) {
                    var item=identify(path);
                    if (item!=null) result.add(item);
                    if (result.size()>256) throw new ApiException(422,"TOO_MANY_PACKAGES","请将候选包数量限制在 256 个以内");
                }
            }
            result.sort(Comparator.comparing(PackageFile::name));
            return result;
        } catch (IOException | DirectoryIteratorException ex) {
            throw new ApiException(422,"PACKAGE_DIRECTORY","安装包目录不可读或不受支持");
        }
    }
    public synchronized Inspection inspect(String id) {
        if (running!=null) throw new ApiException(409,"INSPECT_BUSY","已有识别任务，请查看进度");
        var item=packages().stream().filter(p->p.id().equals(id)).findFirst()
                .orElseThrow(()->new ApiException(409,"PACKAGE_CHANGED","文件不存在或已变化，请刷新列表"));
        var job=begin(item.name(),"开始检查");
        sourceIds.put(job.id(),item.id());
        worker.submit(()->run(job,item,null));
        return job;
    }

    private Inspection begin(String name,String stage) { return begin(name,stage,null); }
    private synchronized Inspection begin(String name,String stage,Plan plan) {
        if (running!=null || changingPassword) throw new ApiException(409,"INSPECT_BUSY","已有任务，请稍后重试");
        var job=new Inspection(UUID.randomUUID().toString(),name,Instant.now(),"RUNNING",List.of(stage),null,null,plan==null?"inspect":plan.options().operation(),0,plan==null?0:plan.size());
        if (history.size()>=30) {
            String first=history.keySet().iterator().next();
            history.remove(first);
            sourceIds.remove(first);
        }
        history.put(job.id(),job);
        running=job.id();
        cancelled=false;
        return job;
    }
    public Inspection upload(String name,long length,InputStream input) {
        if (name==null || name.length()>255 || name.length()<=4 || !name.toLowerCase(Locale.ROOT).endsWith(".zip")
                || name.contains("/") || name.contains("\\") || name.contains(":") || name.codePoints().anyMatch(Character::isISOControl))
            throw new ApiException(400,"INVALID_FILENAME","请选择本机 ZIP 文件，文件名不能包含路径");
        if (length<=0 || length>MAX_UPLOAD)
            throw new ApiException(length>MAX_UPLOAD?413:400,"INVALID_SIZE","需要提供有效文件长度，最大 2 GiB");
        var job=begin(name,"正在接收本机 ZIP");
        return receive(length,input,job,null,null);
    }
    private Inspection receive(long length,InputStream input,Inspection job,Plan plan,String sudo) {
        try {
            // 文件名只用于界面展示。临时通道移交给校验任务，所有退出路径都关闭通道。
            Path path=KylinFiles.directory(spool).resolve(job.id()+".part");
            var channel=FileChannel.open(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.READ,
                    StandardOpenOption.WRITE,StandardOpenOption.DELETE_ON_CLOSE,LinkOption.NOFOLLOW_LINKS);
            boolean submitted=false;
            try {
                byte[] bytes=new byte[65536];
                long remaining=length;
                var sha=plan==null?null:MessageDigest.getInstance("SHA-256");
                while (remaining>0) {
                    if (cancelled) throw new IOException();
                    int n=input.read(bytes,0,(int)Math.min(bytes.length,remaining));
                    if (n<0) throw new EOFException();
                    if (sha!=null) sha.update(bytes,0,n);
                    var block=ByteBuffer.wrap(bytes,0,n);
                    while (block.hasRemaining()) channel.write(block);
                    remaining-=n;
                }
                if (input.read()!=-1) throw new IOException();
                if (plan==null) worker.submit(()->run(job,null,channel));
                else {
                    if (!HexFormat.of().formatHex(sha.digest()).equals(plan.digest())) {
                        update(job,"FAILED","安装包已变化，未连接目标主机",null,null);
                        return task(job.id());
                    }
                    channel.position(0);
                    worker.submit(()->execute(job,plan,channel,sudo));
                }
                submitted=true;
                return job;
            } finally {
                if (!submitted) channel.close();
            }
        } catch (IOException | RuntimeException | NoSuchAlgorithmException ex) {
            update(job,"FAILED","文件接收中断或本机临时空间不足",null,null);
            throw new ApiException(422,"UPLOAD_FAILED","文件接收失败，请检查文件及本机临时空间");
        }
    }

    private void run(Inspection job, PackageFile item, FileChannel upload) {
        try {
            var inspector=new PackageInspector(()->cancelled,step->update(job,"RUNNING",step,null,null));
            PackageInspector.Result result;
            if (upload!=null) {
                try (upload) { result=inspector.inspect(upload); }
            } else {
                Path path=directory.resolve(item.name());
                if (!item.equals(identify(path))) throw new IOException();
                result=inspector.inspect(path);
                if (!item.equals(identify(path))) throw new IOException();
            }
            String match=compare(result);
            update(job,"SUCCEEDED","完成只读检查 · "+match,result,match);
        } catch (ApiException ex) {
            update(job,"FAILED",ex.getMessage(),null,null);
        } catch (IOException | RuntimeException ex) {
            update(job,"FAILED","ZIP 无法读取、内容损坏或文件已更改",null,null);
        }
    }
    private synchronized void update(Inspection job,String status,String message,PackageInspector.Result result,String match) {
        var logs=new ArrayList<>(history.get(job.id()).logs());
        boolean stopped=cancelled && "inspect".equals(job.operation());
        if (stopped && status.equals("RUNNING")) return;
        logs.add(stopped?"已取消识别":message);
        history.put(job.id(),new Inspection(job.id(),job.name(),job.started(),stopped?"CANCELLED":status,
                List.copyOf(logs),stopped?null:result,stopped?null:match,job.operation(),history.get(job.id()).transferred(),job.size()));
        if (!status.equals("RUNNING")) running=null;
    }
    private String compare(PackageInspector.Result r) {
        boolean known=false;
        for (var row:catalog.entries()) {
            if (!row.version().equals(r.version())) continue;
            known=true;
            if (row.sha256().equals(r.sha256()) && row.install().equals(r.hashes().get("install.sh"))
                    && row.uninstall().equals(r.hashes().get("uninstall.sh"))) return "样本匹配";
        }
        return known?"校验不符":"待适配";
    }
    public synchronized Inspection task(String id) {
        var job=history.get(id);
        if (job==null) throw new ApiException(404,"TASK_NOT_FOUND","未找到识别任务");
        return job;
    }
    public synchronized Inspection active() { return history.get(running); }
    public synchronized List<Inspection> history() { return List.copyOf(history.values()).reversed(); }
    public synchronized Inspection cancel(String id) {
        var job=task(id);
        if (id.equals(running)) cancelled=true;
        return job;
    }
    private static void valid(boolean ok) {
        if (!ok) throw new ApiException(400,"INVALID_OPTIONS","操作与系统、模块、平台或卸载模式不匹配");
    }

    public Preview preview(Options o) {
        var blockers=new ArrayList<String>();
        Map<String,String> parameters=Map.of();
        long minimum=0;
        PackageInspector.Result source=null;
        boolean recheckIp=false;
        String protection;
        boolean addons=o.meter() || o.cable() || o.hangzhou() || o.uploadServerType()!=null;
        if ("install".equals(o.operation())) {
            valid(o.mode()==null && ("smoke".equals(o.system()) || ("current".equals(o.system()) && !addons)));
            valid(o.uploadServerType()==null || "shenhong".equals(o.uploadServerType()) || "shenhong_nanrui".equals(o.uploadServerType()));
            var job=task(o.inspectionId());
            if (!"样本匹配".equals(job.match())) throw new ApiException(409,"PACKAGE_UNVERIFIED","请完成已登记样本的校验");
            String original;
            synchronized (this) { original=sourceIds.get(job.id()); }
            if (original!=null && packages().stream().noneMatch(p->p.id().equals(original)))
                throw new ApiException(409,"PACKAGE_CHANGED","安装包已变化，请重新识别");
            var result=job.result();
            source=result;
            minimum=result.size()+result.expanded()+result.database();
            parameters=Map.of("_CLIENT_MODEL_",o.system(),
                    "_APP_NAME_","smoke".equals(o.system())?"火灾极早期预警系统":"剩余电流预警系统",
                    "_METER_FLAG_",o.meter()?"1":"0","_CABLE_FLAG_",o.cable()?"1":"0",
                    "_HZ_FLAG_",o.hangzhou()?"1":"0","_smoke_cable_",Boolean.toString(o.cable()),
                    "_alarmio_hz_",Boolean.toString(o.hangzhou()),
                    "_upload_server_type_",Objects.requireNonNullElse(o.uploadServerType(),""));
            protection="已有目录、数据库或残留数据未核清前禁止覆盖";
        } else {
            valid("uninstall".equals(o.operation()) && !addons && o.system()==null && o.inspectionId()==null
                    && o.mode()!=null && Set.of("keep","backup","purge").contains(o.mode()));
            recheckIp=!"keep".equals(o.mode());
            protection=switch(o.mode()) {
                case "keep" -> "保留数据库、配置、附件和 EMQX 持久化数据，排除于清理范围之外";
                case "backup" -> "先核对备份位置、容量、摘要及隔离恢复结果，未通过不得删除原件";
                default -> "将永久删除业务数据，不可恢复。须单独核对不可逆影响";
            };
        }
        String target="未连接";
        StationProbe.Report report=null;
        Plan plan=null;
        if (o.connectionId()!=null) {
            var c=kylin.connection();
            if (c==null || !c.connected() || !c.connectionId().equals(o.connectionId()))
                throw new ApiException(409,"SSH_DISCONNECTED","连接已变化，请重新检查");
            target=c.username()+"@"+c.host()+":"+c.port();
            report=scan(c.connectionId());
            String digest=source==null?report.facts().receipt():source.sha256();
            var approval=deployment.approval();
            plan=new Plan(UUID.randomUUID().toString(),Instant.now().plusSeconds(300),c,o,report,
                    minimum,digest,source==null?0:source.size(),approval);
            blockers.addAll(deployment.blockers(plan,report,0));
            String version=source==null?report.facts().version():source.version();
            if (catalog.entries().stream().noneMatch(row->row.sha256().equals(digest) && row.version().equals(version)))
                blockers.add("未找到匹配的受管版本与摘要，不能执行");
            if (approval!=null && !approval.version().equals(version)) blockers.add("版本与授权不一致");
        } else blockers.add("请连接目标主机后重新预览");
        boolean allowed=plan!=null && blockers.isEmpty();
        if (allowed) deployment.save(plan);
        return new Preview(o,target,blockers,allowed,parameters,minimum,protection,recheckIp,
                allowed?plan.id():null,allowed?plan.expires():null,report);
    }

    public Inspection submit(Confirmation confirmation,long length,InputStream file) {
        return submit(confirmation,length,file,null);
    }
    public Inspection submit(Confirmation confirmation,long length,InputStream file,String sudo) {
        Plan plan;
        Inspection job;
        synchronized (this) {
            if (running!=null || changingPassword) throw new ApiException(409,"INSPECT_BUSY","当前有任务正在执行");
            plan=deployment.consume(confirmation,file!=null);
            if (plan.install() && (length!=plan.size() || length<=0 || length>MAX_UPLOAD))
                throw new ApiException(409,"PACKAGE_CHANGED","安装包长度已变化，请重新选包");
            job=begin((plan.install()?"安装":"卸载")+" · "+plan.host().host(),"已确认计划 "+plan.id(),plan);
        }
        if (file!=null) return receive(length,file,job,plan,sudo);
        worker.submit(()->execute(job,plan,null,sudo));
        return job;
    }
    private synchronized void progress(Inspection job,long bytes) {
        var current=history.get(job.id());
        if (bytes!=job.size() && bytes-current.transferred()<1048576L) return;
        history.put(job.id(),new Inspection(job.id(),job.name(),job.started(),current.status(),current.logs(),
                null,null,job.operation(),bytes,job.size()));
    }
    private void execute(Inspection job,Plan plan,FileChannel file,String sudo) {
        var changed=new java.util.concurrent.atomic.AtomicBoolean();
        String status;
        String message;
        try (file) {
            kylin.withStation(plan.host().connectionId(),(host,client)->deployment.execute(plan,host,client,
                    file==null?null:Channels.newInputStream(file),job.id(),sudo,()->cancelled,step->{
                        if (cancelled) throw new ApiException(409,"CANCELLED","已在阶段边界停止");
                        update(job,"RUNNING",step,null,null);
                    },bytes->progress(job,bytes),()->changed.set(true)));
            status="SUCCEEDED";
            message="操作完成并通过独立复查，未重启";
        } catch (ApiException ex) {
            boolean unknown=Set.of("SSH_COMMAND_TIMEOUT","SSH_IO_ERROR","SSH_EXIT_UNKNOWN","SSH_OUTPUT_LIMIT").contains(ex.code());
            status=unknown?"UNKNOWN_REMOTE_STATE":changed.get()?"PARTIAL":cancelled?"CANCELLED":"FAILED";
            message=ex.getMessage();
        } catch (IOException | RuntimeException ex) {
            status=changed.get()?"UNKNOWN_REMOTE_STATE":"FAILED";
            message="任务异常，请核对目标状态，不要直接重试";
        }
        update(job,status,message,null,null);
    }
    @PreDestroy public void close() { cancelled=true; worker.shutdown(); }
}
