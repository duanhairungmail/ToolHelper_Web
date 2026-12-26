package com.toolhelper.software;

import com.toolhelper.kylin.KylinModels.Connection;
import com.toolhelper.kylin.KylinSshClient;
import com.toolhelper.support.ApiException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/** 单独确认的改密操作。仅保留待确认的目标，不缓存口令或终端输出。 */
public final class RootPassword {
    public record Ticket(String id, String connectionId, String fingerprint, String target, Instant expiresAt) {}
    public record Change(String id, String connectionId, String fingerprint, Boolean confirmed,
                         String sudoPassword, String newPassword, String repeatPassword) {
        @Override public String toString() { return "Change[redacted]"; }
    }
    private Ticket pending;
    private static String target(Connection host) {
        return host.username()+"@"+host.host()+":"+host.port();
    }
    private static void authorize(Connection host, StationDeployment.Approval approval) {
        if (approval==null || !approval.operations().contains("root-password")
                || !host.fingerprint().equals(approval.fingerprint()) || !host.username().equals(approval.username())
                || !host.host().equals(approval.dedicatedHost()) || host.port()!=22
                || !"kylin".equalsIgnoreCase(host.system().get("os"))
                || !host.system().getOrDefault("uid","").matches("[1-9][0-9]*"))
            throw new ApiException(403,"PASSWORD_NOT_AUTHORIZED","仅限单独授权的麒麟主机和普通 SSH 用户设置 root 密码");
    }
    public synchronized Ticket prepare(Connection host, StationDeployment.Approval approval) {
        authorize(host,approval);
        pending=new Ticket(UUID.randomUUID().toString(),host.connectionId(),host.fingerprint(),target(host),Instant.now().plusSeconds(300));
        return pending;
    }
    private static boolean valid(String input) {
        return input!=null && input.length()<=2048 && input.codePoints().noneMatch(Character::isISOControl);
    }
    public synchronized void consume(Change change, Connection host, StationDeployment.Approval approval) {
        var ticket=pending;
        if (ticket==null || !ticket.id().equals(change.id()) || !ticket.expiresAt().isAfter(Instant.now())
                || !ticket.connectionId().equals(change.connectionId()) || !ticket.fingerprint().equals(change.fingerprint())
                || !ticket.connectionId().equals(host.connectionId()) || !ticket.fingerprint().equals(host.fingerprint())
                || !ticket.target().equals(target(host)))
            throw new ApiException(409,"PASSWORD_EXPIRED","确认已失效或目标已变化，请重新核对主机");
        pending=null;
        authorize(host,approval);
        if (!Boolean.TRUE.equals(change.confirmed()) || !valid(change.newPassword()) || change.newPassword().isBlank()
                || !change.newPassword().equals(change.repeatPassword()) || !valid(change.sudoPassword()))
            throw new ApiException(400,"INVALID_PASSWORD_CHANGE","请核对确认项、两次新密码及 sudo 密码格式");
    }

    private static final Pattern FIRST=Pattern.compile(
            "(?:Changing password for (?:user )?root\\.?\\s+)?New (?:UNIX )?password:");
    private static final Pattern SECOND=Pattern.compile("Retype new (?:UNIX )?password:");
    private static final Pattern SUCCESS=Pattern.compile(
            "passwd: (?:all authentication tokens updated successfully\\.?|password updated successfully\\.?)");

    // SSH 数据可任意分片。每次只消费已完整识别的提示，重复提示及策略警告均不补发密码。
    public static void execute(KylinSshClient ssh, Change change) {
        var deadline=System.nanoTime()+Duration.ofSeconds(25).toNanos();
        try (var channel=ssh.rootPasswordChannel()) {
            int offset=0, sent=0;
            boolean sudoSent=false;
            while (System.nanoTime()<deadline) {
                boolean closed=channel.closed();
                String output=channel.output();
                String prompt=output.substring(offset).strip();
                if (closed && sent==2 && Integer.valueOf(0).equals(channel.exitCode()) && SUCCESS.matcher(prompt).matches()) return;
                if (prompt.contains("BAD PASSWORD") || prompt.contains("Sorry, try again") || prompt.contains("Authentication token manipulation error"))
                    throw new ApiException(403,"PASSWORD_REJECTED","sudo 认证或密码策略未通过，已停止，未重试");
                if (closed) break;
                if (sent==0 && !sudoSent && prompt.equals("[TOOLHELPER_SUDO]")) {
                    if (change.sudoPassword().isEmpty())
                        throw new ApiException(403,"SUDO_REQUIRED","请填写当前 SSH 用户的 sudo 密码");
                    channel.send(change.sudoPassword());
                    sudoSent=true;
                } else if (sent==0 && FIRST.matcher(prompt).matches()) {
                    channel.send(change.newPassword());
                    sent++;
                } else if (sent==1 && SECOND.matcher(prompt).matches()) {
                    channel.send(change.repeatPassword());
                    sent++;
                } else {
                    if ((prompt.endsWith(":") && !(sent==2 && prompt.equals("passwd:")))
                            || prompt.endsWith("[TOOLHELPER_SUDO]")) break;
                    channel.pause();
                    continue;
                }
                offset=output.length();
            }
        }
        throw new ApiException(502,"PASSWORD_UNCONFIRMED","提示异常、超时或未收到改密成功回执，请现场核对，勿直接重试");
    }
}
