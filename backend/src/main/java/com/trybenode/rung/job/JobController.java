package com.trybenode.rung.job;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/jobs")
public class JobController {
    private final JobMetadataService jobs;
    public JobController(JobMetadataService jobs) { this.jobs = jobs; }
    @PostMapping public JobMetadataService.JobMetadata create(@Valid @RequestBody JobMetadataService.Create request, @AuthenticationPrincipal Jwt jwt) {
        return jobs.create(request, jwt.getSubject());
    }
    @GetMapping("/{id}") public JobMetadataService.JobMetadata get(@PathVariable long id, @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        boolean arbiter = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_rung.arbiter"));
        return jobs.get(id, jwt.getSubject(), arbiter);
    }
}
