package com.trybenode.rung.dispute;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/support/disputes")
public class DisputeDetailController {
    private final DisputeDetailService details;
    public DisputeDetailController(DisputeDetailService details) { this.details=details; }
    @GetMapping("/{jobId}/{index}")
    public DisputeDetailService.Detail get(@PathVariable long jobId, @PathVariable int index,
            @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        boolean arbiter=auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("SCOPE_rung.arbiter"));
        return details.get(jobId,index,jwt.getSubject(),arbiter);
    }
}
