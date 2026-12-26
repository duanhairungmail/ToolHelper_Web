package com.toolhelper.software;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.kylin.*;
import com.toolhelper.kylin.KylinModels.Connection;
import com.toolhelper.service.*;
import com.toolhelper.service.SoftwareService.*;
import com.toolhelper.software.StationDeployment.*;
import com.toolhelper.support.ApiException;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StationDeploymentTest {
    @TempDir Path root;
    final Connection host=new Connection("id","192.0.2.5",22,"operator","key",true,
            Map.of("uid","1000","os","kylin","arch","x86_64"),Instant.MAX);
    final String digest="dfbeff41a967783af315b7d5bf4b932dc9fe66b17773441fd9f9d0da76e92b0a";
    final String version="YDY-2025060001";
    final KylinOpsService ops=mock(KylinOpsService.class);
    final KylinSshClient ssh=mock(KylinSshClient.class);
    final List<String> stages=new ArrayList<>();
    SoftwareService service;
    boolean installed=true;
    String installation=UUID.randomUUID().toString();
    String fail="",port="no";
    String probe() {
        String result="complete=yes\nfree=9000000\nwritable=yes\nnoexec=no\ninstalled=50000\n";
        for (String name:List.of("bash","unzip","sha256sum","systemctl","sudo","ss","tar","flock","xdg-user-dir"))
            result+=name+"=yes\n";
        for (String p:List.of("5432","8088","1883")) result+=p+"="+port+"\n";
        return result+(installed?"directory=present\ninstallation="+installation+"\nreceipt="+digest+"\nversion="+version+"\n":"directory=absent\nreceipt=none\n");
    }
    @Test void dedicatedMachineAllowsOnlyVerifiedBaseInstall() {
        installed=false;
        var deployment=new StationDeployment(root,"",new JsonMapper());
        var report=StationProbe.parse(host,KylinProbe.labels(probe()));
        for (String address:List.of(host.host(),"192.0.2.6")) {
            var approval=new Approval("key","operator",version,digest,"hash",Set.of("install","purge"),256,address,null);
            for (boolean addon:List.of(true,false)) {
                var options=new Options("install","pkg","smoke",addon,false,false,null,null,"id");
                var plan=new Plan("p",Instant.MAX,host,options,report,1024,digest,10,approval);
                assertEquals(address.equals(host.host()) && !addon,deployment.blockers(plan,report,0).isEmpty());
            }
        }
    }
    @BeforeEach void setup() throws Exception {
        var json=new JsonMapper();
        var folder=Files.createDirectories(root.resolve("software/adapters"));
        byte[] adapter;
        try (var in=getClass().getResourceAsStream("/software/station.sh")) { adapter=in.readAllBytes(); }
        Files.write(folder.resolve("station.sh"),adapter);
        var a=new Approval("key","operator",version,digest,KylinFiles.hash(adapter),Set.of("install","keep","backup","purge","root-password"),256,host.host(),true);
        byte[] encoded=json.writeValueAsBytes(a);
        Files.write(folder.getParent().resolve("deployment.json"),encoded);
        var receipt=new Receipt(installation,host.host(),host.port(),host.fingerprint(),host.username(),digest,version);
        KylinFiles.writeNew(folder.getParent().resolve("receipts").resolve(installation+".json"),json.writeValueAsBytes(receipt));
        service=new SoftwareService(ToolHelperProperties.forTests(root),json,ops,"","",KylinFiles.hash(encoded));
        when(ops.connection()).thenReturn(host);
        when(ops.inspectStation("id")).thenAnswer(i->StationProbe.parse(host,KylinProbe.labels(probe())));
        doAnswer(i->{ i.<BiConsumer<Connection,KylinSshClient>>getArgument(1).accept(host,ssh);return null; })
                .when(ops).withStation(eq("id"),any());
        when(ssh.run(anyString(),eq(false),isNull(),anyInt(),any())).thenAnswer(i->{
            String cmd=i.getArgument(0);
            if (cmd.equals(StationProbe.SCRIPT)) return new KylinSshClient.Reply(0,probe(),"");
            if (cmd.contains("/bin/bash ./station.sh ")) {
                String step=cmd.split("station.sh ")[1].split(" ")[0];
                stages.add(step);
                if (fail.equals("cancel-"+step)) service.cancel(service.active().id());
                if (fail.equals("missing-"+step)) return new KylinSshClient.Reply(0,"","");
                if (step.equals(fail)) return new KylinSshClient.Reply(1,"","sensitive output");
                if (step.equals("removed")) { installed=false;port="no"; }
                if (step.equals("verify")) {
                    int start=cmd.indexOf(".toolhelper-")+".toolhelper-".length();
                    installation=cmd.substring(start,start+36);
                    installed=true;port="yes";
                }
                return new KylinSshClient.Reply(0,"ok:"+step,"");
            }
            return new KylinSshClient.Reply(0,"","");
        });
    }
    @AfterEach void close() { if (service!=null) service.close(); }
    @Test void installApprovalDoesNotGrantPasswordChanges() {
        var passwords=new RootPassword();
        var installOnly=new Approval("key","operator",version,digest,"hash",Set.of("install"),256,host.host(),true);
        assertEquals(403,assertThrows(ApiException.class,()->passwords.prepare(host,installOnly)).status());
        var anotherHost=new Approval("key","operator",version,digest,"hash",Set.of("root-password"),256,"192.0.2.6",true);
        assertEquals(403,assertThrows(ApiException.class,()->passwords.prepare(host,anotherHost)).status());
        for (String input:List.of("valid","bad\nline","")) {
            var change=new RootPassword.Change(service.preparePassword("id").id(),"id","key",!input.equals("valid"),"",input,input);
            assertEquals(400,assertThrows(ApiException.class,()->service.changePassword(change)).status());
        }
        verify(ssh,never()).rootPasswordChannel();
    }
    @Test void passwordBoundToHostAndConsumedOnce() {
        var ticket=service.preparePassword("id");
        var wrong=new RootPassword.Change(ticket.id(),"id","key",true,"fixture","one","two");
        assertEquals("INVALID_PASSWORD_CHANGE",assertThrows(ApiException.class,()->service.changePassword(wrong)).code());
        assertEquals("PASSWORD_EXPIRED",assertThrows(ApiException.class,()->service.changePassword(wrong)).code());
        ticket=service.preparePassword("id");
        var drift=new RootPassword.Change(ticket.id(),"id","other",true,"fixture","abc","abc");
        assertThrows(ApiException.class,()->service.changePassword(drift));
        verify(ssh,never()).rootPasswordChannel();
        assertFalse(wrong.toString().contains("fixture"));
        var channel=mock(KylinSshClient.Interactive.class);
        when(ssh.rootPasswordChannel()).thenReturn(channel);
        when(channel.closed()).thenReturn(false,false,true);
        String first="New password:",second=first+"Retype new password:";
        when(channel.output()).thenReturn(first,second,second+"passwd: password updated successfully");
        when(channel.exitCode()).thenReturn(0);
        var valid=new RootPassword.Change(ticket.id(),"id","key",true,"","abc","abc");
        service.changePassword(valid);
        verify(channel,times(2)).send("abc");
        assertThrows(ApiException.class,()->service.changePassword(valid));
        verify(ssh,times(1)).rootPasswordChannel();
    }
    @Test void noResendForUnknownOrRejectedPrompt() {
        for (var prompt:List.of("Current password:","New password:","BAD PASSWORD: rejected")) {
            var channel=mock(KylinSshClient.Interactive.class);
            when(ssh.rootPasswordChannel()).thenReturn(channel);
            when(channel.output()).thenReturn("New password:","New password:"+prompt);
            var change=new RootPassword.Change(service.preparePassword("id").id(),"id","key",true,"","abc","abc");
            assertThrows(ApiException.class,()->service.changePassword(change));
            verify(channel,times(1)).send("abc");
            verify(channel).close();
        }
    }
    Preview uninstall(String mode) {
        return service.preview(new Options("uninstall",null,null,false,false,false,null,mode,"id"));
    }
    Inspection finished(Inspection job) throws Exception {
        for(int n=0;n<600 && job.status().equals("RUNNING");n++) {
            Thread.sleep(50);job=service.task(job.id());
        }
        return job;
    }
    @Test void automaticScanOneUseAndIpConfirmation() throws Exception {
        var plan=uninstall("backup");
        verify(ops).inspectStation("id");
        assertTrue(plan.executable(),plan.blockers().toString());
        assertThrows(ApiException.class,()->service.submit(new Confirmation(plan.planId(),true,false,"bad",false),0,null));
        var body=new Confirmation(plan.planId(),true,false,host.host(),false);
        var result=finished(service.submit(body,0,null));
        assertEquals("SUCCEEDED",result.status(),result.logs().toString());
        assertEquals(List.of("check","stop","stopped","backup","restore_check","uninstall","removed"),stages);
        assertThrows(ApiException.class,()->service.submit(body,0,null));
    }
    @Test void stopAfterFailedRecoveryCheck() throws Exception {
        fail="restore_check";
        var body=new Confirmation(uninstall("backup").planId(),true,false,host.host(),false);
        var result=finished(service.submit(body,0,null));
        assertEquals("PARTIAL",result.status());
        assertFalse(stages.contains("uninstall"));
        assertFalse(result.logs().toString().contains("sensitive"));
    }
    @Test void unknownInstallationCannotBeRemoved() {
        installation=UUID.randomUUID().toString();
        assertFalse(uninstall("keep").executable());
        assertFalse(uninstall("purge").executable());
    }
    @Test void missingAcknowledgementStopsEvenOnZeroExit() throws Exception {
        fail="missing-check";
        var body=new Confirmation(uninstall("keep").planId(),true,false,null,false);
        assertEquals("FAILED",finished(service.submit(body,0,null)).status());
        assertEquals(List.of("check"),stages);
    }
    @Test void cancellationAtStageBoundaryDoesNotDeleteData() throws Exception {
        fail="cancel-stop";
        var body=new Confirmation(uninstall("keep").planId(),true,false,null,false);
        assertEquals("PARTIAL",finished(service.submit(body,0,null)).status());
        assertEquals(List.of("check","stop"),stages);
    }
    @Test void rejectsDriftPurgeAndInvalidApproval() throws Exception {
        var plan=uninstall("purge");
        assertThrows(ApiException.class,()->service.submit(new Confirmation(plan.planId(),true,false,host.host(),false),0,null));
        port="yes";
        var result=finished(service.submit(new Confirmation(plan.planId(),true,false,host.host(),true),0,null));
        assertEquals("FAILED",result.status());
        verify(ssh,never()).upload(anyString(),any(byte[].class),any());
        Files.writeString(root.resolve("software/adapters/station.sh"),"changed");
        assertFalse(uninstall("keep").executable());
    }
    @Test void realArchiveWithIsolatedTransport() throws Exception {
        String sample=System.getProperty("software.sample");
        Assumptions.assumeTrue(sample!=null);
        installed=false;
        Path file=Path.of(sample);
        var length=Files.size(file);
        Inspection source;
        try (var in=Files.newInputStream(file)) {
            source=finished(service.upload("更名.zip",length,in));
        }
        for (String platform:Arrays.asList(null,"shenhong","shenhong_nanrui")) {
            for (int mask=0;mask<8;mask++) {
                var choice=new Options("install",source.id(),"smoke",(mask&1)!=0,(mask&2)!=0,(mask&4)!=0,platform,null,"id");
                var plan=service.preview(choice);
                assertTrue(plan.executable(),plan.blockers().toString());
            }
        }
        assertTrue(service.preview(new Options("install",source.id(),"current",false,false,false,null,null,"id")).executable());
        assertThrows(ApiException.class,()->service.preview(new Options("install",source.id(),"current",true,false,false,null,null,"id")));
        var options=new Options("install",source.id(),"smoke",true,false,false,"shenhong",null,"id");
        var preview=service.preview(options);
        assertTrue(preview.executable(),preview.blockers().toString());
        var body=new Confirmation(preview.planId(),true,true,null,false);
        assertThrows(ApiException.class,()->service.submit(body,1,InputStream.nullInputStream()));
        fail="permissions";
        var interrupted=new Confirmation(service.preview(options).planId(),true,true,null,false);
        try (var in=Files.newInputStream(file)) {
            var result=finished(service.submit(interrupted,length,in));
            assertEquals("PARTIAL",result.status());
            assertTrue(result.logs().getLast().contains("chmod +x -R /data/usershare/firestation"));
            assertEquals(List.of("check","extract","permissions"),stages);
        }
        stages.clear();
        fail="";
        var approved=new Confirmation(service.preview(options).planId(),true,true,null,false);
        try (var in=Files.newInputStream(file)) {
            var result=finished(service.submit(approved,length,in));
            assertEquals("SUCCEEDED",result.status(),result.logs().toString());
        }
        assertEquals(List.of("check","extract","permissions","configure","install","verify"),stages);
        verify(ssh,times(2)).uploadPackage(anyString(),any(),eq(length),any(),any());
        assertFalse(service.preview(options).executable());
    }
}
