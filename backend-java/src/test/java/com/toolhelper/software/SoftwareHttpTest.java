package com.toolhelper.software;

import com.toolhelper.ToolHelperApplication;
import com.toolhelper.kylin.KylinModels;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.core.FileAppender;
import org.slf4j.LoggerFactory;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class SoftwareHttpTest {
    @TempDir Path root;
    private final JsonMapper json=new JsonMapper();
    private String base,token;
    private HttpClient client;
    private JsonNode upload(String filename, HttpRequest.BodyPublisher file, int expected) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create(base+"/packages/upload"))
                .header("Content-Type","application/octet-stream")
                .header("X-ToolHelper-Filename",java.net.URLEncoder.encode(filename,java.nio.charset.StandardCharsets.UTF_8));
        if (token!=null) builder.header("X-ToolHelper-Session",token);
        var result=client.send(builder.PUT(file).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(expected,result.statusCode(),result.body());
        return json.readTree(result.body()).path("data");
    }

    private JsonNode call(String path,String body,int expected) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(base+path));
        if (token!=null) request.header("X-ToolHelper-Session",token);
        if (body!=null) request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        var response=client.send(request.build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(expected,response.statusCode(),response.body());
        return json.readTree(response.body()).path("data");
    }
    @Test void localOnlyAndFailClosed() throws Exception {
        var app=new SpringApplication(ToolHelperApplication.class);
        var folder=Files.createDirectories(root.resolve("software/packages"));
        Files.writeString(folder.resolve("业务 包.ZIP"),"not a zip");
        Files.writeString(folder.resolve("hidden.txt"),"not listed");
        try (var context=app.run("--server.port=0","--toolhelper.data-root="+root,"--spring.main.banner-mode=off");
             var http=HttpClient.newHttpClient()) {
            client=http;
            var host="http://127.0.0.1:"+((WebServerApplicationContext)context).getWebServer().getPort();
            base=host+"/api/v1/software";
            call("/packages",null,401);
            upload("test.zip",HttpRequest.BodyPublishers.ofString("bad"),401);
            var session=http.send(HttpRequest.newBuilder(URI.create(host+"/api/v1/session"))
                    .header("X-ToolHelper-Client","web").GET().build(),HttpResponse.BodyHandlers.ofString());
            token=json.readTree(session.body()).path("data").path("token").asString();
            var files=call("/packages",null,200);
            assertEquals(1,files.size());
            call("/packages/inspect","{\"packageId\":\"../bad.zip\"}",409);
            call("/packages/inspect","{\"path\":\"../bad.zip\"}",400);
            var id=files.get(0).path("id").asString();
            var job=call("/packages/inspect",json.writeValueAsString(Map.of("packageId",id)),200);
            String path="/tasks/"+job.path("id").asString();
            for (int n=0;n<50 && "RUNNING".equals(job.path("status").asString());n++) {
                Thread.sleep(40);
                job=call(path,null,200);
            }
            assertEquals("FAILED",job.path("status").asString());
            assertEquals(1,call("/history",null,200).size());
            upload("../test.zip",HttpRequest.BodyPublishers.ofString("test"),400);
            upload("test.zip",HttpRequest.BodyPublishers.noBody(),400);
            var uploaded=upload("新 名称+1.ZIP",HttpRequest.BodyPublishers.ofByteArray(new byte[65536]),200);
            assertEquals("新 名称+1.ZIP",uploaded.get("name").asString());
            var uploadPath="/tasks/"+uploaded.get("id").asString();
            for (int n=0;n<50 && "RUNNING".equals(uploaded.get("status").asString());n++) {
                Thread.sleep(40);
                uploaded=call(uploadPath,null,200);
            }
            assertEquals("FAILED",uploaded.get("status").asString());
            try (var filesLeft=Files.list(root.resolve("software/incoming"))) {
                assertEquals(0,filesLeft.count());
            }
            call("/scans","{\"connectionId\":\"expired\"}",409);
            call("/verifications","{\"connectionId\":\"expired\"}",409);
            for (String mode:List.of("keep","backup","purge")) {
                String body=json.writeValueAsString(Map.of("operation","uninstall","mode",mode,"meter",false,"cable",false,"hangzhou",false));
                var plan=call("/plans",body,200);
                assertFalse(plan.get("executable").asBoolean());
                assertEquals(!mode.equals("keep"),plan.get("recheckIp").asBoolean());
                assertFalse(plan.get("protection").asString().isBlank());
            }
            String invalid="{\"operation\":\"install\",\"system\":\"current\",\"meter\":true,\"cable\":false,\"hangzhou\":false}";
            call("/plans",invalid,400);
            call("/plans",invalid.replace("current","smoke").replace("}",",\"uploadServerType\":\"\"}"),400);
            for (String endpoint:List.of("/executions","/root-password","/catalogs/apply")) call(endpoint,"{}",409);
        } finally {
            // Windows 上只释放本测试启动的服务持有的日志句柄。
            Logger logger=(Logger)LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
            logger.iteratorForAppenders().forEachRemaining(appender->{
                if (appender instanceof FileAppender<?> file && file.getFile()!=null
                        && Path.of(file.getFile()).equals(root.resolve("logs/service.log"))) {
                    logger.detachAppender(appender);
                    appender.stop();
                }
            });
        }
    }
    @Test void noPortOrProcessIsNotProofOfShutdown() {
        var c=new KylinModels.Connection("id","test",22,"user","fingerprint",true,Map.of(),Instant.now());
        var report=StationProbe.parse(c,Map.of("complete","yes","free","2048","8088","no","java","visible"));
        assertEquals("可见同名进程",report.items().get("java"));
        assertEquals("未确认",report.items().get("gaussdb"));
        assertEquals("未见监听",report.items().get("TCP 8088"));
        assertEquals("未知",report.items().get("TCP 5432"));
        assertEquals(2048L,report.availableKiB());
    }
}
