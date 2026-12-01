package com.trybenode.rung.identity;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/identity/me")
public class IdentityController {
    public record Profile(String fullName,String dateOfBirth) {}
    private final IdentityProfileService profiles;
    private final IdentitySubmissionService submissions;
    private final IdentityAnalysisService analysis;
    private final IdentityCaseStore cases;
    private final IdentityReviewerService reviews;
    private final IdentityGate gate;
    public IdentityController(IdentityProfileService profiles,IdentitySubmissionService submissions,IdentityAnalysisService analysis,IdentityCaseStore cases,IdentityReviewerService reviews,IdentityGate gate) {
        this.profiles=profiles; this.submissions=submissions; this.analysis=analysis; this.cases=cases; this.reviews=reviews; this.gate=gate;
    }
    @PutMapping("/profile")
    public ResponseEntity<Void> profile(@AuthenticationPrincipal Jwt jwt,@RequestBody Profile profile) {
        profiles.save(jwt.getSubject(),profile.fullName(),profile.dateOfBirth()); return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @PostMapping(value="/documents",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String,UUID>> submit(@AuthenticationPrincipal Jwt jwt,@RequestParam String country,@RequestParam String type,@RequestParam String number,@RequestPart MultipartFile document) {
        UUID id=submissions.submit(jwt.getSubject(),country,type,number,document);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("caseId",id));
    }
    @PostMapping("/cases/{id}/compare")
    public ResponseEntity<Void> compare(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {
        analysis.compare(id,jwt.getSubject()); return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @GetMapping("/status")
    public ResponseEntity<IdentityCaseStore.Status> status(@AuthenticationPrincipal Jwt jwt) {
        gate.requireEnabled(); return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cases.status(jwt.getSubject()));
    }
    @DeleteMapping
    public ResponseEntity<Void> erase(@AuthenticationPrincipal Jwt jwt) {
        reviews.eraseSubject(jwt.getSubject()); return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
