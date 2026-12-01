package com.trybenode.rung.evidence;

import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/jobs/{jobId}/milestones/{index}/evidence")
public class EvidenceController {
    private final EvidenceService evidence;
    public EvidenceController(EvidenceService evidence) { this.evidence = evidence; }
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public EvidenceService.Evidence upload(@PathVariable long jobId, @PathVariable int index, @RequestPart("file") MultipartFile file,
                                           @RequestParam(value="sha256Hex", required=false) String hash, @AuthenticationPrincipal Jwt jwt) {
        return evidence.upload(jobId, index, jwt.getSubject(), file, hash);
    }
    @GetMapping public List<EvidenceService.Evidence> list(@PathVariable long jobId, @PathVariable int index, @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        return evidence.list(jobId, index, jwt.getSubject(), isArbiter(auth));
    }
    @GetMapping("/{id}") public ResponseEntity<byte[]> download(@PathVariable long jobId, @PathVariable int index, @PathVariable UUID id,
                                                               @AuthenticationPrincipal Jwt jwt, Authentication auth) {
        var data = evidence.download(jobId, index, id, jwt.getSubject(), isArbiter(auth));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(data.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(id.toString()).build().toString())
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "no-store").body(data.content());
    }
    private static boolean isArbiter(Authentication auth) { return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_rung.arbiter")); }
}
