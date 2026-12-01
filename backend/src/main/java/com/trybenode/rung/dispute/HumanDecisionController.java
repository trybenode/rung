package com.trybenode.rung.dispute;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/support/disputes/{jobId}/{index}")
public class HumanDecisionController {
    public record Request(@NotBlank String ruling, Integer splitBpsToFreelancer, @NotBlank @Size(max=4000) String reason) {}
    private final HumanDecisionService decisions;
    public HumanDecisionController(HumanDecisionService decisions) { this.decisions = decisions; }
    @PostMapping("/decision") @ResponseStatus(HttpStatus.CREATED)
    public HumanDecisionService.Decision record(@PathVariable long jobId, @PathVariable int index, @Valid @RequestBody Request request,
            @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        boolean arbiter = authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_rung.arbiter"));
        return decisions.record(jobId, index, jwt.getSubject(), arbiter, request.ruling(), request.splitBpsToFreelancer(), request.reason());
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> status(ResponseStatusException error) {
        String detail = error.getReason() == null ? "Unable to record the decision." : error.getReason();
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("detail", detail));
    }
}
