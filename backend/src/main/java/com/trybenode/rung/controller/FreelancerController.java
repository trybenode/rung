package com.trybenode.rung.controller;

import com.trybenode.rung.dto.FreelancerResponse;
import com.trybenode.rung.service.FreelancerService;
import jakarta.validation.constraints.Pattern;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/freelancers")
@Validated
public class FreelancerController {

    private final FreelancerService freelancerService;

    public FreelancerController(FreelancerService freelancerService) {
        this.freelancerService = freelancerService;
    }

    @GetMapping("/{address}")
    public FreelancerResponse getFreelancerProfile(
            // @pattern performs validation on the address to ensure it is a valid Stellar
            // public address format
            @PathVariable @Pattern(regexp = "^G[A-Z2-7]{55}$", message = "Invalid Stellar public address format") String address) {
        return freelancerService.getFreelancerProfile(address);
    }

    @PostMapping("/me")
    public FreelancerResponse createMyProfile(
            @AuthenticationPrincipal Jwt jwt) {

        return freelancerService.createMyProfile(jwt.getSubject());
    }


}
