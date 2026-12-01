package com.trybenode.rung.identity;

import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/identity/reviews")
public class IdentityReviewController {
    public record Decision(boolean approve,String code) {}
    private final IdentityReviewerService reviews;
    public IdentityReviewController(IdentityReviewerService reviews) { this.reviews=reviews; }
    @GetMapping
    public ResponseEntity<List<IdentityReviewerService.QueueItem>> queue(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.queue(jwt.getSubject()));
    }
    @GetMapping("/{id}")
    public ResponseEntity<IdentityReviewerService.Detail> detail(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.detail(id,jwt.getSubject()));
    }
    @GetMapping("/{id}/document")
    public ResponseEntity<byte[]> document(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id) {
        var document=reviews.document(id,jwt.getSubject());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(document.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"identity-document\"")
                .header("X-Content-Type-Options","nosniff").body(document.bytes());
    }
    @PostMapping("/{id}/decision")
    public ResponseEntity<Void> decide(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestBody Decision decision) {
        reviews.decide(id,jwt.getSubject(),decision.approve(),decision.code()); return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
