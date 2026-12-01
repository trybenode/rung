package com.trybenode.rung.identity;

import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/identity/cases")
public class IdentityHoldController {
    public record Hold(boolean hold,String reason) {}
    private final IdentityReviewerService reviews;
    public IdentityHoldController(IdentityReviewerService reviews) { this.reviews=reviews; }
    @PutMapping("/{id}/hold")
    public ResponseEntity<Void> hold(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestBody Hold hold) {
        reviews.hold(id,jwt.getSubject(),hold.hold(),hold.reason()); return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
