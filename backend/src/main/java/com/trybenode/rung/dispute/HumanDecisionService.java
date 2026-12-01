package com.trybenode.rung.dispute;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.trybenode.rung.job.ContractActionReadiness;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HumanDecisionService {
    public record Decision(UUID id, long jobId, int index, String reviewer, String ruling, Integer splitBpsToFreelancer,
                           String reason, String rulingHash, String status, OffsetDateTime createdAt) {}
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    private final DisputeReviewService reviews;
    private final DisputeSealService seals;
    public HumanDecisionService(JdbcTemplate jdbc, OnChainJobReader chain, DisputeReviewService reviews, DisputeSealService seals) { this.jdbc = jdbc; this.chain = chain; this.reviews = reviews; this.seals = seals; }
    @Transactional
    public Decision record(long jobId, int index, String actor, boolean arbiterScope, String ruling, Integer split, String reason) {
        if (!arbiterScope) throw forbidden();
        if (ruling == null || !List.of("ToFreelancer", "ToClient", "Split").contains(ruling) || reason == null || reason.isBlank() || reason.length() > 4000)
            throw bad("Invalid human decision");
        if (ruling.equals("Split") ? split == null || split < 1 || split > 9999 : split != null) throw bad("Invalid split share");
        var dispute = chain.getDispute(jobId, index);
        if (actor.equals(dispute.job().client()) || actor.equals(dispute.job().freelancer())) throw forbidden();
        ContractActionReadiness.requireEvidenceWindowClosed(chain,dispute);
        Boolean exists = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM milestone_metadata WHERE job_id=? AND milestone_index=?)", Boolean.class, jobId, index);
        if (!Boolean.TRUE.equals(exists)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Milestone metadata not found");
        seals.lockOpen(jobId,index);
        String contextHash = reviews.contextFingerprint(dispute);
        UUID id = UUID.randomUUID();
        String hash = hashDecision(id, jobId, index, actor, ruling, split, reason);
        OffsetDateTime created = jdbc.queryForObject("INSERT INTO human_decisions (id,job_id,milestone_index,reviewer_address,ruling,split_bps,reason,ruling_hash,chain_snapshot_sha256,context_sha256) VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING created_at",
                OffsetDateTime.class, id, jobId, index, actor, ruling, split, reason, hash, DisputeFingerprint.of(dispute), contextHash);
        seals.seal(jobId,index,id,actor);
        return new Decision(id, jobId, index, actor, ruling, split, reason, hash, "RECORDED_NOT_SUBMITTED", created);
    }
    static String hashDecision(UUID id, long jobId, int index, String actor, String ruling, Integer split, String reason) {
        JsonObject body = new JsonObject(); body.addProperty("id", id.toString()); body.addProperty("jobId", jobId); body.addProperty("index", index);
        body.addProperty("reviewer", actor); body.addProperty("ruling", ruling);
        if (split == null) body.add("splitBpsToFreelancer", JsonNull.INSTANCE); else body.addProperty("splitBpsToFreelancer", split);
        body.addProperty("reason", reason);
        return sha256(body.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static String sha256(byte[] data) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static ResponseStatusException forbidden() { return new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorized to review this dispute"); }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
