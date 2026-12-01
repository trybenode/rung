package com.trybenode.rung.dispute;

import com.trybenode.rung.stellar.OnChainJobReader;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/support/disputes/{jobId}/{index}")
public class DisputeSealController {
    private final DisputeSealService seals;
    private final OnChainJobReader chain;
    public DisputeSealController(DisputeSealService seals, OnChainJobReader chain) { this.seals=seals; this.chain=chain; }
    @PostMapping("/unseal") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@PathVariable long jobId, @PathVariable int index, @AuthenticationPrincipal Jwt jwt) {
        var job=chain.getDispute(jobId,index).job();
        if (jwt.getSubject().equals(job.client()) || jwt.getSubject().equals(job.freelancer()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Conflicted reviewer");
        seals.release(jobId,index,jwt.getSubject());
    }
}
