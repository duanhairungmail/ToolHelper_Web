package com.toolhelper.validation;

import com.toolhelper.support.ApiException;
import java.net.URI;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 单次操作绑定已登录目标。原始用户和连接凭据只在服务端处理。 */
public final class StationParameters {
    public record Change(String connectionId, String action, String id, Map<String,String> values,
                         Map<String,String> original, boolean confirmed) {
        @Override public String toString() { return "StationChange[REDACTED]"; }
    }
    private static final String LOCATION = "/location/locationinfo/";
    private static final String GATE = "/device/gatewayinfo/";
    private static final String DEVICE = "/device/deviceinfo/";
    private static final String TASK = "/quartz/scheduleJob/";
    private final TargetApiClient client;
    private boolean submitted;
    private final URI origin;
    private final String token;
    public StationParameters(TargetApiClient client, URI origin, String token) {
        this.client = client; this.origin = origin; this.token = token;
    }
    private JsonNode get(String path, Map<String,String> params) throws InterruptedException {
        return client.stationRequest(origin, token, "GET", path, params);
    }
    private JsonNode get(String path) throws InterruptedException { return get(path, Map.of()); }
    private static ApiException invalid(String message) { return new ApiException(422, "STATION_PARAMETER_ERROR", message); }
    private static Map<String,String> fields(JsonNode node, String... keys) {
        var result = new LinkedHashMap<String,String>();
        for (String key : keys) result.put(key, TargetApiClient.value(node, key));
        return result;
    }
    private static List<JsonNode> array(JsonNode node) {
        if (!node.isArray()) throw invalid("站端列表响应结构异常");
        var result = new ArrayList<JsonNode>();
        node.forEach(result::add);
        return result;
    }
    private static String id(JsonNode row) {
        String id = TargetApiClient.value(row, "id");
        if (id.isBlank()) throw invalid("站端对象缺少 ID");
        return id;
    }
    private static JsonNode find(List<JsonNode> rows, String id) {
        return rows.stream().filter(row -> id(row).equals(id)).findFirst().orElseThrow(() -> invalid("对象已变更，请重新读取"));
    }
    private List<JsonNode> pages(String base) throws InterruptedException {
        var result = new ArrayList<JsonNode>();
        var seen = new HashSet<String>();
        for (int page = 1; page <= 1000; page++) {
            JsonNode body = get(base + "list", Map.of("pageNo", Integer.toString(page), "pageSize", "100"));
            var rows = array(body.path("data"));
            int total = body.path("totalCount").asInt(-1);
            if (total < 0) throw invalid("分页总数缺失");
            for (var row : rows) if (!seen.add(id(row))) throw invalid("分页结果重复，请刷新");
            result.addAll(rows);
            if (result.size() == total) return result;
            if (rows.isEmpty() || result.size() > total) throw invalid("列表不完整，请刷新");
        }
        throw invalid("列表超出分页上限");
    }
    private JsonNode currentStation() throws InterruptedException {
        var row = get(LOCATION + "getStationLocation");
        id(row);
        return row;
    }
    private Map<String,String> site(JsonNode row) {
        var result = fields(row, "id", "locName", "mqttUserName");
        result.put("mqttUserName", TargetApiClient.decrypt(result.get("mqttUserName")));
        result.put("passwordSet", String.valueOf(!TargetApiClient.value(row,"mqttPwd").isBlank()));
        return result;
    }
    private static Map<String,String> gateway(JsonNode row) { return fields(row,"id","name","mqttDownTopic","mqttUpTopic"); }
    private static Map<String,String> device(JsonNode row) {
        return fields(row,"id","deviceName","deviceType","deviceSpecType","comAddress","gateId","locId","gateName","locName");
    }
    private static Map<String,String> port(JsonNode row) { return fields(row,"id","ioNum","ioName","alarmFlag","deviceIds"); }
    private List<JsonNode> alarms(String loc) throws InterruptedException { return array(get("/index/getAlarmRefConfig",Map.of("locId",loc))); }
    private JsonNode task() throws InterruptedException {
        var page = get(TASK+"list",Map.of("pageNo","1","pageSize","100")).path("page");
        var rows = array(page.path("list"));
        if (page.path("count").asInt(-1) != rows.size()) throw invalid("任务列表不完整");
        var jobs = rows.stream().filter(r -> "com.amtf.firesys.task.DataCollectionTask".equals(TargetApiClient.value(r,"className"))).toList();
        if (jobs.size()!=1) throw invalid("无法唯一定位站端采集任务");
        return get(TASK+"queryById",Map.of("id",id(jobs.getFirst()))).path("scheduleJob");
    }
    private JsonNode user() throws InterruptedException { return get("/sys/user/info_station").path("user"); }
    public Object read(String module) throws InterruptedException {
        return switch (module) {
            case "station" -> Map.of("rows",List.of(site(currentStation())));
            case "gateways" -> Map.of("rows",pages(GATE).stream().map(StationParameters::gateway).toList());
            case "equipment" -> Map.of("rows",pages(DEVICE).stream().map(StationParameters::device).toList(),
                    "gateways",pages(GATE).stream().map(StationParameters::gateway).toList(),"stations",List.of(fields(currentStation(),"id","locName")));
            case "io" -> Map.of("rows",array(get("/index/getIOConfig")).stream().map(StationParameters::port).toList(),
                    "devices",pages(DEVICE).stream().filter(r -> "smoke".equals(TargetApiClient.value(r,"deviceType"))).map(StationParameters::device).toList());
            case "settings" -> {
                var u=user(); var job=task(); id(job);
                yield Map.of("userId",id(u),"codeSet",!TargetApiClient.value(u,"resetPwd").isEmpty(),
                        "task",fields(job,"id","cronExpression","status"),
                        "alarms",alarms(id(currentStation())).stream().map(r->fields(r,"id","alarmType","alarmData")).toList());
            }
            default -> throw invalid("未知站端模块");
        };
    }
    public Object change(String module, Change c) throws InterruptedException {
        submitted = false;
        if (!c.confirmed || c.original==null || c.values==null || c.id==null || c.action==null) throw invalid("提交缺少确认或原始数据");
        try {
            return switch(module) {
            case "station" -> saveSite(c);
            case "gateways","equipment" -> catalog(module.equals("gateways"),c);
            case "io" -> savePort(c);
            case "settings" -> settings(c);
            default -> throw invalid("未知站端模块");
            };
        } catch (TargetApiClient.AuthException e) {
            throw e;
        } catch (ApiException e) {
            if (submitted) throw new ApiException(502, "STATION_READBACK_FAILED", "站端已接受写入，回读未完成：" + e.getMessage());
            throw e;
        }
    }
    private static void unchanged(Map<String,String> fresh, Map<String,String> original, String... keys) {
        for (String key : keys) if (!Objects.equals(fresh.get(key),original.get(key)))
            throw new ApiException(409,"STATION_CONFLICT","对象已变化，请重新读取后再编辑");
    }
    private static String required(Change c,String key) {
        String value=c.values.get(key);
        if(value==null || value.isBlank() || value.length()>2048) throw invalid("必填参数无效："+key);
        return value;
    }
    private static String number(String value,int max) {
        try { int n=Integer.parseInt(value); if(n>=0 && n<=max)return Integer.toString(n); }
        catch(NumberFormatException ignored) { }
        throw invalid("数值超出范围 0–"+max);
    }
    private void post(String path,Map<String,String> form) throws InterruptedException {
        client.stationRequest(origin,token,"POST",path,form);
        submitted = true;
    }
    private static Map<String,Object> verified(boolean matches) {
        return Map.of("verified",matches,"message",matches?"提交成功，站端回读一致":"已提交，站端回读不一致，请核对当前值");
    }
    private Object saveSite(Change c) throws InterruptedException {
        var row=currentStation();
        if(!"save".equals(c.action)||!id(row).equals(c.id))throw invalid("只支持编辑当前站点");
        unchanged(site(row),c.original,"locName","mqttUserName");
        var form=fields(row,"id","officeId","locType","locGrade","parentId","parentIds","longitude","latitude","phoneNum",
                "stationKey","serverAddr","serverPort","mqttBroker","mqttPwd","createBy","createDate");
        form.put("locName",required(c,"locName"));
        form.put("mqttUserName",TargetApiClient.encrypt(required(c,"mqttUserName")));
        String pwd=c.values.getOrDefault("password","");
        if(!pwd.isEmpty()) form.put("mqttPwd",TargetApiClient.encrypt(pwd));
        post(LOCATION+"save",form);
        var after=currentStation();
        return verified(id(after).equals(c.id)&&fields(after,"locName","mqttUserName","mqttPwd").entrySet().stream()
                .allMatch(e->Objects.equals(e.getValue(),form.get(e.getKey()))));
    }
    private Object catalog(boolean gate, Change c) throws InterruptedException {
        String base=gate?GATE:DEVICE;
        var before=pages(base);
        boolean create=c.action.equals("create");
        var editKeys=gate?new String[]{"name"}:new String[]{"deviceName","deviceSpecType","comAddress","gateId","locId"};
        var form=new LinkedHashMap<String,String>();
        if(!create){
            find(before,c.id);
            var old=get(base+"queryById",Map.of("id",c.id));
            if(!id(old).equals(c.id))throw invalid("详情 ID 不一致");
            unchanged(fields(old,editKeys),c.original,editKeys);
            if(!gate && !"smoke".equals(TargetApiClient.value(old,"deviceType")))throw invalid("请选择极早期设备");
            if(c.action.equals("delete")){
                if(gate && pages(DEVICE).stream().anyMatch(r->c.id.equals(TargetApiClient.value(r,"gateId"))))throw invalid("该网关仍有关联设备");
                if(!gate && array(get("/index/getIOConfig")).stream().anyMatch(r->ids(TargetApiClient.value(r,"deviceIds")).contains(c.id)))throw invalid("请先在输出口解除设备绑定");
                client.stationRequest(origin,token,"DELETE",base+"delete",Map.of("ids",c.id));
                submitted = true;
                return verified(pages(base).stream().noneMatch(r->id(r).equals(c.id)));
            }
            if(!c.action.equals("save"))throw invalid("未知档案操作");
            form.putAll(fields(old,"id","officeId","createBy","createDate"));
            if(!gate)form.putAll(fields(old,"deviceFactory","deviceOwner","deviceOwnerPhone","deviceSpec","deviceAddress","deviceRemark","sortNo","deviceProtocal"));
        } else {
            var station=currentStation();
            form.put("officeId",TargetApiClient.value(station,"officeId"));
            if(!gate) form.put("deviceProtocal","modbus");
        }
        for(String k:editKeys)form.put(k,required(c,k));
        if(!gate){
            if(!Set.of("smoke_a","smoke_b").contains(form.get("deviceSpecType")))throw invalid("未知极早期型号");
            find(pages(GATE),form.get("gateId"));
            if(!form.get("locId").equals(id(currentStation())) && !form.get("locId").equals(c.original.get("locId")))throw invalid("安装位置不存在");
            form.put("deviceType","smoke");
        }
        post(base+"save",form);
        String savedId=c.id;
        if(create){
            Set<String> known=new HashSet<>();before.forEach(r->known.add(id(r)));
            var added=pages(base).stream().filter(r->!known.contains(id(r)) && Arrays.stream(editKeys)
                    .allMatch(k->form.get(k).equals(TargetApiClient.value(r,k)))).toList();
            if(added.size()!=1)return verified(false);
            savedId=id(added.getFirst());
        }
        var after=get(base+"queryById",Map.of("id",savedId));
        return verified(savedId.equals(id(after)) && Arrays.stream(editKeys).allMatch(k->form.get(k).equals(TargetApiClient.value(after,k))));
    }
    private static Set<String> ids(String csv) {
        var result=new TreeSet<String>();
        for(String s:csv.split(","))if(!s.isBlank())result.add(s.trim());
        return result;
    }
    private Object savePort(Change c) throws InterruptedException {
        if(!"save".equals(c.action))throw invalid("未知输出口操作");
        var row=find(array(get("/index/getIOConfig")),c.id);
        unchanged(port(row),c.original,"deviceIds","alarmFlag","ioNum");
        var form=fields(row,"id","ioNum","ioName","createBy","createDate");
        var selected=ids(c.values.getOrDefault("deviceIds",""));
        var devices=pages(DEVICE);
        for(String id:selected)if(!"smoke".equals(TargetApiClient.value(find(devices,id),"deviceType")))throw invalid("仅支持极早期设备");
        form.put("deviceIds",String.join(",",selected));
        form.put("alarmFlag",number(required(c,"alarmFlag"),9999));
        post("/index/saveIOConfig",form);
        var after=port(find(array(get("/index/getIOConfig")),c.id));
        return verified(after.get("ioNum").equals(form.get("ioNum")) && after.get("alarmFlag").equals(form.get("alarmFlag"))
                && ids(after.get("deviceIds")).equals(selected));
    }
    private Object settings(Change c) throws InterruptedException {
        if(c.action.equals("task")){
            var job=task();
            if(!id(job).equals(c.id))throw invalid("采集任务已改变");
            unchanged(fields(job,"cronExpression"),c.original,"cronExpression");
            var form=fields(job,"id","name","group","status","isInfo","className","description","createBy","createDate");
            String expression=required(c,"cronExpression").trim();
            form.put("cronExpression",expression);
            post(TASK+"save",form);
            var after=task();
            return verified(c.id.equals(id(after)) && expression.equals(TargetApiClient.value(after,"cronExpression")));
        }
        var u=user();
        // 原客户端在修改敏感设置前使用当前登录名重新验证密码。
        client.login(origin,new ValidationModels.LoginRequest(origin.getHost(),origin.getPort(),origin.getScheme(),
                TargetApiClient.decrypt(TargetApiClient.value(u,"loginName")),required(c,"confirmPassword"),"AES_CBC","FORM",true));
        if(c.action.equals("code")){
            if(!c.id.equals(id(u)))throw invalid("当前登录用户已改变");
            var form=fields(u,"id","name","loginName","roleIds");
            if(form.get("roleIds").isBlank())throw invalid("无法确认用户原角色");
            form.put("oldLoginName",form.get("loginName"));
            String code=required(c,"resetPwd");
            form.put("resetPwd",TargetApiClient.encrypt(code));
            post("/api/sys/user/saveStationUser",form);
            var after=user();
            return verified(c.id.equals(id(after)) && code.equals(TargetApiClient.value(after,"resetPwd")));
        }
        if(!"alarms".equals(c.action))throw invalid("未知系统设置操作");
        String loc=id(currentStation());var rows=alarms(loc);
        var expected=new HashMap<String,String>();
        for(var row:rows) expected.put(id(row),TargetApiClient.value(row,"alarmData"));
        if(!expected.equals(c.original)||!expected.keySet().equals(c.values.keySet().stream().filter(k->!k.equals("confirmPassword")).collect(java.util.stream.Collectors.toSet())))
            throw invalid("参考阈值列表已变化，请重新读取");
        var entries=new ArrayList<Map<String,String>>();
        for(var row:rows){
            var entry=fields(row,"id","locId","sortNum","alarmType");
            String value=number(required(c,id(row)),Integer.MAX_VALUE);
            entry.put("alarmData",value);expected.put(id(row),value);entries.add(entry);
        }
        post("/index/saveAlarmRefConfig",Map.of("json",JsonMapper.builder().build().writeValueAsString(entries)));
        var actual=new HashMap<String,String>();
        for(var row:alarms(loc))actual.put(id(row),TargetApiClient.value(row,"alarmData"));
        return verified(expected.equals(actual));
    }
}
