package com.trybenode.rung.dispute;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/support/disputes/{jobId}/{index}")
public class SettlementController {
    public record Request(@NotNull UUID decisionId) {}
    private final SettlementService settlement;
    public SettlementController(SettlementService settlement) { this.settlement = settlement; }
    @PostMapping("/rule") @ResponseStatus(HttpStatus.ACCEPTED)
    public SettlementService.Status rule(@PathVariable long jobId, @PathVariable int index, @Valid @RequestBody Request request,
            @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return settlement.submit(jobId,index,request.decisionId(),jwt.getSubject(),arbiter(auth));
    }
    @GetMapping("/settlement")
    public SettlementService.Status status(@PathVariable long jobId, @PathVariable int index, @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return settlement.status(jobId,index,jwt.getSubject(),arbiter(auth));
    }
    @PostMapping("/settlement/recover")
    public SettlementService.Status recover(@PathVariable long jobId, @PathVariable int index, @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return settlement.recover(jobId,index,jwt.getSubject(),arbiter(auth));
    }
    private static boolean arbiter(Authentication auth) { return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_rung.arbiter")); }
}
