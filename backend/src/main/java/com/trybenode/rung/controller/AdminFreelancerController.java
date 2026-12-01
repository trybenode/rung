package com.trybenode.rung.controller;

import com.trybenode.rung.dto.FreelancerResponse;
import com.trybenode.rung.service.FreelancerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/freelancers")
public class AdminFreelancerController {
    private final FreelancerService service;
    public AdminFreelancerController(FreelancerService service) { this.service = service; }
    public record VerifyRequest(@NotBlank String tier) {}
    @PostMapping("/{address}/verify")
    public FreelancerResponse verify(@PathVariable String address, @Valid @RequestBody VerifyRequest request,
                                     @AuthenticationPrincipal Jwt actor) {
        return service.verifyProfile(address, request.tier(), actor.getSubject());
    }
}
