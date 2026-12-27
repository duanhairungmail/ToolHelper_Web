package com.toolhelper.validation;

import com.toolhelper.support.ApiException;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class StationParametersTest {
    private final JsonMapper json = new JsonMapper();
    private TargetFixture target;
    private TargetApiClient client;
    private StationParameters station;
    private final List<Map<String,String>> writes = new ArrayList<>();

    @BeforeEach void setup() throws Exception {
        target = new TargetFixture();
        client = target.client();
        station = new StationParameters(client, target.origin(), "fixture-token");
    }
    @AfterEach void close() { client.close(); target.close(); }
    private Map<String,String> form(HttpExchange exchange) {
        try {
            var result = new LinkedHashMap<String,String>();
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            for (String pair : body.split("&")) {
                var parts = pair.split("=",2);
                if(parts.length == 2) result.put(URLDecoder.decode(parts[0],StandardCharsets.UTF_8),URLDecoder.decode(parts[1],StandardCharsets.UTF_8));
            }
            writes.add(result);
            return result;
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }
    private void reply(HttpExchange ex, Object value) { TargetFixture.reply(ex,200,json.writeValueAsString(value)); }
    private static StationParameters.Change edit(String id, Map<String,String> values, Map<String,String> original) {
        return new StationParameters.Change("connection","save",id,values,original,true);
    }
    @Test void siteEditsPreserveCredentialsAndConnectionFieldsAndReturnOnlyRedactedReadback() throws Exception {
        var row = new HashMap<>(Map.of("id","site","locName","before","mqttUserName",TargetApiClient.encrypt("user"),"mqttPwd",TargetApiClient.encrypt("secret"),"mqttBroker","tcp://example","serverPort","1883"));
        target.handler=ex->{
            if(ex.getRequestMethod().equals("GET")) reply(ex,row);
            else { row.putAll(form(ex)); reply(ex,Map.of("success",true)); }
        };
        var original=Map.of("locName","before","mqttUserName","user");
        var values=Map.of("locName","after","mqttUserName","user2");
        assertEquals(true,((Map<?,?>)station.change("station",edit("site",values,original))).get("verified"));
        assertEquals(TargetApiClient.encrypt("secret"),writes.getFirst().get("mqttPwd"));
        assertEquals("tcp://example",writes.getFirst().get("mqttBroker"));
        String read=station.read("station").toString();
        assertTrue(read.contains("user2")); assertFalse(read.contains(row.get("mqttPwd")));
        assertEquals("STATION_CONFLICT",assertThrows(ApiException.class,()->station.change("station",edit("site",values,original))).code());
        assertEquals(1,writes.size());
    }
    @Test void ioAcceptsZeroAndAnEmptyBindingSetAndDetectsReadbackMismatch() throws Exception {
        var row=new HashMap<>(Map.of("id","p","ioNum","1","alarmFlag","42","deviceIds","d","ioName","输出"));
        target.handler=ex->{
            switch(ex.getRequestURI().getPath()){
                case "/index/getIOConfig" -> reply(ex,List.of(row));
                case "/device/deviceinfo/list" -> reply(ex,Map.of("totalCount",1,"data",List.of(Map.of("id","d","deviceType","smoke"))));
                default -> {var saved=form(ex);row.put("deviceIds",saved.get("deviceIds"));reply(ex,Map.of("success",true));}
            }
        };
        var result=(Map<?,?>)station.change("io",edit("p",Map.of("alarmFlag","0","deviceIds",""),Map.copyOf(row)));
        assertEquals(false,result.get("verified"));
        assertEquals("",writes.getFirst().get("deviceIds"));assertEquals("0",writes.getFirst().get("alarmFlag"));
    }
    @Test void equipmentEditPreservesUnexposedFieldsAndUsesTheSelectedDeviceId() throws Exception {
        var row=new HashMap<>(Map.of("id","dev","deviceName","A","deviceType","smoke","deviceSpecType","smoke_a","comAddress","1","gateId","g","locId","s","deviceRemark","keep"));
        target.handler=ex->{
            switch(ex.getRequestURI().getPath()){
                case "/device/deviceinfo/list" -> reply(ex,Map.of("totalCount",1,"data",List.of(row)));
                case "/device/deviceinfo/queryById" -> reply(ex,row);
                case "/device/gatewayinfo/list" -> reply(ex,Map.of("totalCount",1,"data",List.of(Map.of("id","g"))));
                case "/location/locationinfo/getStationLocation" -> reply(ex,Map.of("id","s"));
                default -> {row.putAll(form(ex));reply(ex,Map.of("success",true));}
            }
        };
        var edit=new HashMap<>(row);edit.put("deviceSpecType","smoke_b");edit.put("comAddress","2");
        assertEquals(true,((Map<?,?>)station.change("equipment",edit("dev",edit,Map.copyOf(row)))).get("verified"));
        assertEquals("keep",writes.getFirst().get("deviceRemark"));
    }
    @Test void taskReadbackFailureReportsSubmittedWithoutRetrying() {
        var reads=new AtomicInteger();
        target.handler=ex->{
            switch(ex.getRequestURI().getPath()){
                case "/quartz/scheduleJob/list" -> reply(ex, Map.of("page",Map.of("count",1,"list",List.of(Map.of("id","job","className","com.amtf.firesys.task.DataCollectionTask")))));
                case "/quartz/scheduleJob/queryById" -> {
                    if(reads.incrementAndGet()==1) reply(ex,Map.of("scheduleJob",Map.of("id","job","cronExpression","0/10 * * * * ? *")));
                    else TargetFixture.reply(ex,500,"{}");
                }
                default -> {form(ex);reply(ex,Map.of("success",true));}
            }
        };
        var change=new StationParameters.Change("connection","task","job",Map.of("cronExpression","0/20 * * * * ? *"),Map.of("cronExpression","0/10 * * * * ? *"),true);
        assertEquals("STATION_READBACK_FAILED",assertThrows(ApiException.class,()->station.change("settings",change)).code());
        assertEquals(1,writes.size());
    }
    @Test void resetCodeUsesCurrentUserAndPreservesRoles() throws Exception {
        var user = new HashMap<>(Map.of("id","u","name","operator","loginName",TargetApiClient.encrypt("login"),
                "roleIds","r1,r2","resetPwd","previous"));
        target.handler = ex -> {
            if (TargetFixture.loginReply(ex)) return;
            if (ex.getRequestMethod().equals("GET")) reply(ex, Map.of("user", user));
            else {
                var saved = form(ex);
                user.put("resetPwd", TargetApiClient.decrypt(saved.get("resetPwd")));
                reply(ex, Map.of("success",true));
            }
        };
        var change = new StationParameters.Change("connection","code","u",
                Map.of("resetPwd","123","confirmPassword","fixture"), Map.of(), true);
        var result = (Map<?,?>) station.change("settings", change);
        assertEquals(true, result.get("verified"));
        assertEquals("r1,r2", writes.getFirst().get("roleIds"));
        assertFalse(result.toString().contains("123"));
    }

    @Test void alarmChangesCompareByIdAndRejectStaleBaseline() throws Exception {
        var row = new HashMap<>(Map.of("id","a","alarmType","预警","alarmData","12","locId","site","sortNum","1"));
        target.handler = ex -> {
            if (TargetFixture.loginReply(ex)) return;
            switch (ex.getRequestURI().getPath()) {
                case "/sys/user/info_station" -> reply(ex,Map.of("user",Map.of("loginName",TargetApiClient.encrypt("login"))));
                case "/location/locationinfo/getStationLocation" -> reply(ex,Map.of("id","site"));
                case "/index/getAlarmRefConfig" -> reply(ex,List.of(row));
                default -> {
                    var saved = json.readTree(form(ex).get("json")).get(0);
                    row.put("alarmData",saved.path("alarmData").asString());
                    reply(ex,Map.of("success",true));
                }
            }
        };
        var change = new StationParameters.Change("connection","alarms","",
                Map.of("a","23","confirmPassword","fixture"),Map.of("a","12"),true);
        assertEquals(true, ((Map<?,?>) station.change("settings",change)).get("verified"));
        assertThrows(ApiException.class, () -> station.change("settings",change));
        assertEquals(1,writes.size());
    }

    @Test void unconfirmedOperationNeverIssuesARequest() {
        var change=new StationParameters.Change("connection","delete","record",Map.of(),Map.of(),false);
        assertThrows(ApiException.class,()->station.change("gateways",change));
    }
}
