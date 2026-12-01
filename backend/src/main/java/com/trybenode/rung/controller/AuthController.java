
package com.trybenode.rung.controller;

import com.trybenode.rung.service.WalletAuthService;
import com.trybenode.rung.auth.AuthRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final WalletAuthService authService;
    private final AuthRateLimiter limiter;

    public AuthController(WalletAuthService authService, AuthRateLimiter limiter) {
        this.authService = authService;
        this.limiter = limiter;
    }

    public record ChallengeRequest(
            @NotBlank @Size(max = 56) String address) {
    }

    public record VerifyRequest(
            @NotNull UUID challengeId,
            @NotBlank @Size(max = 56) String address,
            @NotBlank @Size(max = 2048) String message,
            @NotBlank @Size(max = 128) String signature) {
    }

    @PostMapping("/challenge")
    public WalletAuthService.ChallengeResponse challenge(
            @Valid @RequestBody ChallengeRequest request, HttpServletRequest http) {
        limiter.check("challenge", http.getRemoteAddr(), 10);

        return authService.createChallenge(
                request.address());
    }

    @PostMapping("/verify")
    public WalletAuthService.TokenResponse verify(
            @Valid @RequestBody VerifyRequest request, HttpServletRequest http) {
        limiter.check("verify", http.getRemoteAddr(), 20);

        return authService.verifyAndIssue(
                request.challengeId(),
                request.address(),
                request.message(),
                request.signature());
    }
}
