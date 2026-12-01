package com.trybenode.rung.job;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import com.trybenode.rung.stellar.OnChainJobReader;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/jobs")
public class ChainJobController {
    public record ActionCheck(@NotBlank String action, @Min(0) Integer index) {}
    private final OnChainJobReader chain;
    public ChainJobController(OnChainJobReader chain) { this.chain=chain; }
    @GetMapping("/{id}/chain")
    public OnChainJobReader.JobView get(@PathVariable long id,@AuthenticationPrincipal Jwt jwt,Authentication auth) {
        var job=chain.getJobView(id);
        authorize(job, jwt, auth);
        return job;
    }
    @PostMapping("/{id}/action-check")
    public ResponseEntity<Void> checkAction(@PathVariable long id,@Valid @RequestBody ActionCheck check,
                                            @AuthenticationPrincipal Jwt jwt,Authentication auth) {
        var job=chain.getJobView(id);
        authorize(job, jwt, auth);
        ContractActionReadiness.requireReady(chain,job,check.action(),check.index());
        return ResponseEntity.noContent().build();
    }
    private static void authorize(OnChainJobReader.JobView job,Jwt jwt,Authentication auth) {
        boolean arbiter=auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("SCOPE_rung.arbiter"));
        if (!jwt.getSubject().equals(job.client()) && !jwt.getSubject().equals(job.freelancer()) && !arbiter)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Not a participant in this job");
    }
}
