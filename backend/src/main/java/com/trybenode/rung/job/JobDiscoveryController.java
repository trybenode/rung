package com.trybenode.rung.job;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/jobs")
public class JobDiscoveryController {
    private final JobDiscoveryService discovery;
    public JobDiscoveryController(JobDiscoveryService discovery) { this.discovery=discovery; }
    @GetMapping public JobDiscoveryService.Page list(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") long afterJobId) {
        return discovery.list(jwt.getSubject(),afterJobId);
    }
}
