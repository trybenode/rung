package com.trybenode.rung.dispute;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/support/disputes")
public class DisputeQueueController {
    private final DisputeQueueService queue;
    public DisputeQueueController(DisputeQueueService queue) { this.queue = queue; }
    @GetMapping public DisputeQueueService.Page open(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue="-1") long afterJobId, @RequestParam(defaultValue="-1") int afterIndex, Authentication auth) {
        boolean arbiter = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_rung.arbiter"));
        return queue.open(jwt.getSubject(), arbiter, afterJobId, afterIndex);
    }
}
