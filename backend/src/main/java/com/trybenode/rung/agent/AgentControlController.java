package com.trybenode.rung.agent;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class AgentControlController {
    private final AgentRunService runs;
    public AgentControlController(AgentRunService runs) { this.runs=runs; }
    @PostMapping("/admin/agent/stop") public void stop(@AuthenticationPrincipal Jwt jwt) { runs.stop(jwt.getSubject()); }
    @PostMapping("/admin/agent/resume") public void resume(@AuthenticationPrincipal Jwt jwt) { runs.resume(jwt.getSubject()); }
    @GetMapping("/support/agent/runs/{id}") public AgentRunService.Status status(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt) { return runs.status(id,jwt.getSubject()); }
}
