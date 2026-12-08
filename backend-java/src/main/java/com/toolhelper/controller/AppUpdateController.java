package com.toolhelper.controller;

import com.toolhelper.appupdate.AppUpdateService;
import com.toolhelper.config.LocalRequestFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/app-update")
public class AppUpdateController {
    private final AppUpdateService service;
    public AppUpdateController(AppUpdateService service) { this.service=service; }
    @GetMapping("/check") public Object check(HttpServletRequest request) throws Exception { return response(request,service.check()); }
    @PostMapping("/download") public ResponseEntity<Object> download(@RequestBody AppUpdateService.DownloadRequest body,
            @RequestHeader("Idempotency-Key") String key,HttpServletRequest request) {
        return ResponseEntity.accepted().body(response(request,service.download(body,key)));
    }
    @GetMapping("/status") public Object status(HttpServletRequest request) { return response(request, Map.of("currentVersion", service.currentVersion(), "tasks", java.util.Optional.ofNullable(service.latestTask()).stream().toList())); }
    @GetMapping("/tasks/{id}") public Object task(@PathVariable String id,HttpServletRequest request) { return response(request,service.task(id)); }
    @PostMapping("/apply") public ResponseEntity<Object> apply(@RequestBody AppUpdateService.ApplyRequest body,
            @RequestHeader("Idempotency-Key") String key,HttpServletRequest request) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,128}")) throw new com.toolhelper.support.ApiException(400,"IDEMPOTENCY_KEY_REQUIRED","需要合法的 Idempotency-Key");
        return ResponseEntity.accepted().body(response(request,service.apply(body,key)));
    }
    private static Map<String,Object> response(HttpServletRequest request,Object data) {
        return Map.of("requestId",request.getAttribute(LocalRequestFilter.REQUEST_ID),"data",data);
    }
}
