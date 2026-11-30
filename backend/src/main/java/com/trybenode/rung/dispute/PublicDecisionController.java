package com.trybenode.rung.dispute;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/jobs/{jobId}/decisions")
public class PublicDecisionController {
    private final PublicDecisionService decisions;

    public PublicDecisionController(PublicDecisionService decisions) {
        this.decisions = decisions;
    }

    @GetMapping
    public ResponseEntity<List<PublicDecisionService.Decision>> list(@PathVariable long jobId,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(decisions.list(jobId, jwt.getSubject()));
    }
}
