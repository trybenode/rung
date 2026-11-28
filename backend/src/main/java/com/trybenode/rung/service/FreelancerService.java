package com.trybenode.rung.service;

import com.trybenode.rung.dto.FreelancerResponse; // DTO for freelancer response
import com.trybenode.rung.entity.FreelancerProfile; // Entity representing freelancer profile from db
import com.trybenode.rung.repository.FreelancerRepository; // Repository interface for accessing freelancer profiles in the database
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FreelancerService {

    private final FreelancerRepository repository;

    public FreelancerService(FreelancerRepository repository) {
        this.repository = repository;
    }

    public FreelancerResponse getFreelancerProfile(String address) {
        FreelancerProfile profile = repository.findById(address)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Freelancer profile not found"));

        return new FreelancerResponse(
                profile.isVerified(),
                profile.getTier(),
                null, // todo use contract approves tier
                profile.getCompletedJobs(),
                profile.getDisputesLost());
    }

}
