package com.toolhelper.controller;

import com.toolhelper.config.LocalRequestFilter;
import com.toolhelper.service.SoftwareService;
import com.toolhelper.support.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/software")
public class SoftwareController {
    public record FileRequest(String packageId) {}
    public record HostRequest(String connectionId) {}
    public record Response(Object requestId,Object data) {}
    private final SoftwareService service;
    private final HttpServletRequest request;
    public SoftwareController(SoftwareService service,HttpServletRequest request) {
        this.service=service;
        this.request=request;
    }
    private Response response(Object data) {
        return new Response(request.getAttribute(LocalRequestFilter.REQUEST_ID),data);
    }
    @GetMapping("/capabilities") public Response capabilities() {
        return response(Map.of("directory",service.directory(),"approvalConfigured",service.configured()));
    }
    @GetMapping("/packages") public Response packages() { return response(service.packages()); }
    @PutMapping(path="/packages/upload", consumes="application/octet-stream")
    public Response upload(@RequestHeader("X-ToolHelper-Filename") String encoded) throws IOException {
        String name;
        try { name=URLDecoder.decode(encoded,StandardCharsets.UTF_8); }
        catch (IllegalArgumentException ex) {
            throw new ApiException(400,"INVALID_FILENAME","无法解析安装包名称");
        }
        return response(service.upload(name,request.getContentLengthLong(),request.getInputStream()));
    }
    @GetMapping("/catalogs/current") public Response catalog() { return response(service.catalog()); }
    @PostMapping("/packages/inspect") public Response inspect(@RequestBody FileRequest body) {
        return response(service.inspect(body.packageId()));
    }
    @GetMapping("/tasks/active") public Response active() { return response(service.active()); }
    @GetMapping("/tasks/{id}") public Response task(@PathVariable String id) { return response(service.task(id)); }
    @GetMapping("/tasks/{id}/logs") public Response logs(@PathVariable String id) { return response(service.task(id).logs()); }
    @DeleteMapping("/tasks/{id}") public Response cancel(@PathVariable String id) { return response(service.cancel(id)); }
    @GetMapping("/history") public Response history() { return response(service.history()); }
    @PostMapping({"/scans","/verifications"}) public Response scan(@RequestBody HostRequest body) {
        return response(service.scan(body.connectionId()));
    }
    @PostMapping("/plans") public Response preview(@RequestBody SoftwareService.Options options) {
        return response(service.preview(options));
    }
    private String sudoPassword() {
        String encoded=request.getHeader("X-ToolHelper-Sudo");
        if (encoded==null) return null;
        try {
            String value=URLDecoder.decode(encoded,StandardCharsets.UTF_8);
            if (value.length()<=2048 && value.codePoints().noneMatch(Character::isISOControl)) return value;
        } catch (IllegalArgumentException ignored) { /* 不回显原值 */ }
        throw new ApiException(400,"INVALID_SUDO_PASSWORD","sudo 密码格式不正确");
    }
    @PostMapping("/executions")
    public Response uninstall(@RequestBody com.toolhelper.software.StationDeployment.Confirmation body) {
        return response(service.submit(body,0,null,sudoPassword()));
    }
    @PutMapping(path="/executions",consumes="application/octet-stream")
    public Response install(@RequestHeader("X-ToolHelper-Plan") String id,
                            @RequestHeader("X-ToolHelper-Confirmed") String confirmed,
                            @RequestHeader("X-ToolHelper-Prepared") String prepared) throws IOException {
        var body=new com.toolhelper.software.StationDeployment.Confirmation(id,"true".equals(confirmed),
                "true".equals(prepared),null,false);
        return response(service.submit(body,request.getContentLengthLong(),request.getInputStream(),sudoPassword()));
    }
    @PostMapping("/root-password/prepare")
    public Response preparePassword(@RequestBody HostRequest body) {
        return response(service.preparePassword(body.connectionId()));
    }
    @PostMapping("/root-password")
    public Response password(@RequestBody com.toolhelper.software.RootPassword.Change body) {
        service.changePassword(body);
        return response(Map.of("changed",true));
    }
    @PostMapping("/catalogs/apply")
    public void disabled() { throw new ApiException(409,"NOT_ACCEPTED","在线清单切换尚未开放"); }
}
