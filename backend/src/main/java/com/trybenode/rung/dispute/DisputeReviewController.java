package com.trybenode.rung.dispute;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/disputes/{jobId}/{index}")
public class DisputeReviewController {
    public record Statement(@NotBlank @Size(max=4000) String statement) {}
    private final DisputeReviewService reviews;
    public DisputeReviewController(DisputeReviewService reviews) { this.reviews = reviews; }
    @PostMapping("/statement") @ResponseStatus(HttpStatus.CREATED)
    public void statement(@PathVariable long jobId, @PathVariable int index, @Valid @RequestBody Statement input, @AuthenticationPrincipal Jwt jwt) {
        reviews.addStatement(jobId, index, jwt.getSubject(), input.statement());
    }
    @PostMapping("/analyze")
    public ArbitrationRecommendation analyze(@PathVariable long jobId, @PathVariable int index, @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return reviews.analyze(jobId, index, jwt.getSubject(), isArbiter(auth));
    }
    @GetMapping("/recommendation")
    public ArbitrationRecommendation latest(@PathVariable long jobId, @PathVariable int index, @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return reviews.latest(jobId, index, jwt.getSubject(), isArbiter(auth));
    }
    private static boolean isArbiter(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_rung.arbiter"));
    }

}
