package com.toolhelper.controller;

import com.toolhelper.config.LocalRequestFilter;
import com.toolhelper.service.NodeRedService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/nodered")
public class NodeRedController {
    public record EditorRequest(String parentOrigin) {}
    public record CredentialRequest(boolean confirmed) {}
    private final NodeRedService service;
    public NodeRedController(NodeRedService service) { this.service = service; }
    @GetMapping("/status") public Object status(HttpServletRequest request) throws Exception { return response(request, service.status()); }
    @GetMapping("/update-check") public Object updateCheck(HttpServletRequest request) throws Exception { return response(request, service.updateCheck()); }
    @GetMapping("/logs") public Object logs(HttpServletRequest request) { return response(request, service.logs()); }
    @GetMapping("/tasks/{id}") public Object task(@PathVariable String id, HttpServletRequest request) { return response(request, service.task(id)); }
    @PostMapping("/editor-session") public Object editorSession(@RequestBody EditorRequest body, HttpServletRequest request) throws Exception {
        return response(request, service.session(body.parentOrigin()));
    }
    @PostMapping("/http-credentials") public Object httpCredentials(@RequestBody CredentialRequest body, HttpServletRequest request) throws Exception {
        return response(request, service.httpCredentials(body.confirmed()));
    }
    @PostMapping("/{action}") public Object command(@PathVariable String action, @RequestBody NodeRedService.Command body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key, HttpServletRequest request) throws Exception {
        return response(request, service.command(action, body, key));
    }
    private Object response(HttpServletRequest request, Object data) {
        return Map.of("requestId", request.getAttribute(LocalRequestFilter.REQUEST_ID), "data", data);
    }
}
