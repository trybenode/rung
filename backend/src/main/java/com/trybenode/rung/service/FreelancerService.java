package com.trybenode.rung.service;

import com.trybenode.rung.dto.FreelancerResponse; // DTO for freelancer response
import com.trybenode.rung.entity.FreelancerProfile; // Entity representing freelancer profile from db
import com.trybenode.rung.repository.FreelancerRepository; // Repository interface for accessing freelancer profiles in the database
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.stellar.sdk.StrKey;
import java.util.Map;

@Service
public class FreelancerService {

    private final FreelancerRepository repository;
    private final JdbcTemplate jdbc;
    private static final Map<String, Long> REVIEW_WINDOWS = Map.of("New", 604800L, "Early", 432000L, "Established", 259200L, "Top", 86400L);

    public FreelancerService(FreelancerRepository repository, JdbcTemplate jdbc) {
        this.repository = repository;
        this.jdbc = jdbc;
    }

    public FreelancerResponse getFreelancerProfile(String address) {
        if (!StrKey.isValidEd25519PublicKey(address)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Stellar address");
        FreelancerProfile profile = repository.findById(address)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Freelancer profile not found"));

        return new FreelancerResponse(
                profile.isVerified(),
                profile.getTier(),
                REVIEW_WINDOWS.get(profile.getTier()),
                profile.getCompletedJobs(),
                profile.getDisputesLost());
    }

    @Transactional
    public FreelancerResponse createMyProfile(String address) {
        if (address == null || !StrKey.isValidEd25519PublicKey(address)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authentication failed: Invalid address format");
        }

        // we do not accept a tier or verified flag from the caller.
        FreelancerProfile profile = repository.findById(address)
                .orElseGet(() -> repository.save(new FreelancerProfile(address)));

        return new FreelancerResponse(
                profile.isVerified(),
                profile.getTier(),
                REVIEW_WINDOWS.get(profile.getTier()),
                profile.getCompletedJobs(),
                profile.getDisputesLost());

    }

    @Transactional
    public FreelancerResponse verifyProfile(String address, String tier, String actor) {
        if (!StrKey.isValidEd25519PublicKey(address) || !REVIEW_WINDOWS.containsKey(tier))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid address or tier");
        FreelancerProfile profile = repository.findById(address)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Freelancer profile not found"));
        profile.verify(tier);
        jdbc.update("UPDATE freelancer_profiles SET tier_origin='MANUAL' WHERE address=?",address);
        jdbc.update("INSERT INTO admin_audit (actor_address, target_address, action, tier) VALUES (?, ?, 'VERIFY', ?)", actor, address, tier);
        return getFreelancerProfile(address);
    }

}
