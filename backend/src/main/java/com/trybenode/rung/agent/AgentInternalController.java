package com.trybenode.rung.agent;

import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

/** These routes use dedicated run-scoped credentials, never a user bearer token. */
@RestController
@RequestMapping("/internal/agent/runs/{id}")
public class AgentInternalController {
    private final AgentTokenService tokens;
    private final AgentRunService runs;
    public AgentInternalController(AgentTokenService tokens,AgentRunService runs) { this.tokens=tokens; this.runs=runs; }
    @PostMapping("/claim") public Map<String,String> claim(@PathVariable UUID id,@RequestHeader(value="Authorization",required=false) String token) {
        runs.claim(id,tokens.verify(token,id)); return Map.of("status","claimed");
    }
    @GetMapping("/check") public Map<String,String> check(@PathVariable UUID id,@RequestHeader(value="Authorization",required=false) String token) {
        runs.check(id,tokens.verify(token,id)); return Map.of("status","running");
    }
    @GetMapping("/evidence/{hash}") public String evidence(@PathVariable UUID id,@PathVariable String hash,@RequestHeader(value="Authorization",required=false) String token) {
        return runs.evidence(id,tokens.verify(token,id),hash).toString();
    }
}
