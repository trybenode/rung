package com.trybenode.rung.dispute;

import com.trybenode.rung.settlement.SettlementGateway;
import com.trybenode.rung.job.ContractActionReadiness;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SettlementService {
    public record Status(UUID id, UUID decisionId, String state, String transactionHash) {}
    private record Stored(UUID id, long jobId, int index, UUID decisionId, String reviewer, String state, String hash, String envelope) {
        Status view() { return new Status(id,decisionId,state,hash); }
    }
    private record Decision(UUID id, String reviewer, String ruling, Integer split, String reason, String hash, String chainHash, String contextHash) {}
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    private final SettlementGateway gateway;
    private final DisputeReviewService reviews;
    private final boolean enabled;
    private final SettlementReservation reservation;
    private final SettlementRecoveryStore recovery;
    public SettlementService(JdbcTemplate jdbc, OnChainJobReader chain, SettlementGateway gateway, DisputeReviewService reviews, SettlementReservation reservation, SettlementRecoveryStore recovery,
                             @Value("${rung.settlement.enabled:false}") boolean enabled) {
        this.jdbc=jdbc; this.chain=chain; this.gateway=gateway; this.reviews=reviews; this.reservation=reservation; this.recovery=recovery; this.enabled=enabled;
    }
    /** Each outbox write must commit before a network submission can occur. */
    @Transactional(propagation = Propagation.NEVER)
    public Status submit(long jobId, int index, UUID decisionId, String actor, boolean arbiterScope) {
        authorize(arbiterScope);
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Settlement is disabled");
        Stored prior = find(jobId,index);
        if (prior != null) {
            if (prior.decisionId().equals(decisionId) && prior.reviewer().equals(actor)) {
                if ("PREPARED".equals(prior.state())) return sendPrepared(prior, loadDecision(jobId,index,decisionId,actor));
                return prior.view();
            }
            if (!"FAILED".equals(prior.state())) throw conflict("A settlement already exists for this milestone");
        }
        Decision decision = loadDecision(jobId,index,decisionId,actor);
        var dispute = verifiedDispute(jobId,index,actor,decision);
        ContractActionReadiness.requireEvidenceWindowClosed(chain,dispute);
        UUID requestId = UUID.randomUUID();
        UUID lease = UUID.randomUUID();
        try {
            reservation.reserve(requestId,jobId,index,decisionId,actor,lease);
        } catch (DuplicateKeyException e) {
            Stored raced = find(jobId,index);
            if (raced != null && raced.decisionId().equals(decisionId) && raced.reviewer().equals(actor)) return raced.view();
            throw conflict("A settlement is already active or exists for this milestone");
        }
        SettlementGateway.Prepared signed;
        try {
            signed = gateway.prepare(dispute, new SettlementGateway.Decision(decision.ruling(),decision.split(),decision.hash()));
            verifiedDispute(jobId,index,actor,decision);
        } catch (RuntimeException e) {
            jdbc.update("UPDATE settlement_requests SET state='FAILED',updated_at=now() WHERE id=? AND state='PREPARING' AND lease_id=?",requestId,lease);
            throw e;
        }
        if (signed.transactionHash() == null || !signed.transactionHash().matches("[0-9a-f]{64}") || signed.signedEnvelope() == null || signed.signedEnvelope().isBlank()) {
            jdbc.update("UPDATE settlement_requests SET state='FAILED',updated_at=now() WHERE id=? AND state='PREPARING' AND lease_id=?",requestId,lease);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Invalid prepared transaction");
        }
        int saved = jdbc.update("UPDATE settlement_requests SET state='PREPARED',tx_hash=?,signed_envelope=?,updated_at=now() WHERE id=? AND state='PREPARING' AND lease_id=? AND lease_until>now()",
                signed.transactionHash(),signed.signedEnvelope(),requestId,lease);
        if (saved != 1) throw conflict("Settlement reservation changed before submission");
        return sendPrepared(new Stored(requestId,jobId,index,decisionId,actor,"PREPARED",signed.transactionHash(),signed.signedEnvelope()),decision);
    }
    private Status sendPrepared(Stored stored, Decision decision) {
        // Reuse the persisted envelope. Never prepare a different transaction for this request.
        var dispute=verifiedDispute(stored.jobId(),stored.index(),stored.reviewer(),decision);
        ContractActionReadiness.requireEvidenceWindowClosed(chain,dispute);
        try {
            gateway.submit(new SettlementGateway.Prepared(stored.hash(),stored.envelope()));
            jdbc.update("UPDATE settlement_requests SET state='PENDING',updated_at=now() WHERE id=? AND state='PREPARED'",stored.id());
        } catch (RuntimeException e) {
            jdbc.update("UPDATE settlement_requests SET state='UNKNOWN',updated_at=now() WHERE id=? AND state='PREPARED'",stored.id());
        }
        Stored current = find(stored.jobId(),stored.index());
        if (current == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Settlement state unavailable");
        return current.view();
    }
    @Transactional(propagation = Propagation.NEVER)
    public Status status(long jobId, int index, String actor, boolean arbiterScope) {
        authorize(arbiterScope);
        Stored row = find(jobId,index);
        if (row == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Settlement not found");
        if (!row.reviewer().equals(actor)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Not the approving reviewer");
        if (row.hash() != null && List.of("PREPARED","PENDING","UNKNOWN").contains(row.state())) {
            SettlementGateway.ChainState status = gateway.status(row.hash());
            if (status == SettlementGateway.ChainState.SUCCESS || status == SettlementGateway.ChainState.FAILED) {
                String state = status == SettlementGateway.ChainState.SUCCESS ? "CONFIRMED" : "FAILED";
                jdbc.update("UPDATE settlement_requests SET state=?,updated_at=now() WHERE id=? AND state IN ('PREPARED','PENDING','UNKNOWN')",state,row.id());
                row = find(jobId,index);
            }
        }
        return row.view();
    }
    @Transactional(propagation = Propagation.NEVER)
    public Status recover(long jobId,int index,String actor,boolean arbiterScope) {
        authorize(arbiterScope);
        Stored row=find(jobId,index);
        if (row==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Settlement not found");
        if (!row.reviewer().equals(actor)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Not the approving reviewer");
        if ("PREPARING".equals(row.state())) {
            if (!recovery.expirePreparation(row.id(),actor)) throw conflict("Preparation lease is active or requires manual investigation");
            return find(jobId,index).view();
        }
        if (row.hash()==null || row.envelope()==null || !List.of("PREPARED","PENDING","UNKNOWN").contains(row.state())) return row.view();
        var confirmed=gateway.status(row.hash());
        if (confirmed!=SettlementGateway.ChainState.NOT_FOUND) return status(jobId,index,actor,arbiterScope);
        long ledger=gateway.expiredAfterLedger(new SettlementGateway.Prepared(row.hash(),row.envelope()));
        if (ledger<0) throw conflict("Transaction outcome is not yet safely recoverable");
        var dispute=chain.getDisputeAtLeast(jobId,index,ledger);
        if (actor.equals(dispute.job().client()) || actor.equals(dispute.job().freelancer())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Conflicted reviewer");
        if (!recovery.expireTransaction(row.id(),row.hash(),actor)) throw conflict("Settlement state changed during recovery");
        return find(jobId,index).view();
    }
    private OnChainJobReader.Dispute verifiedDispute(long jobId, int index, String actor, Decision decision) {
        var dispute = chain.getDispute(jobId,index);
        if (actor.equals(dispute.job().client()) || actor.equals(dispute.job().freelancer())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Conflicted reviewer");
        if (!DisputeFingerprint.of(dispute).equals(decision.chainHash()) || !reviews.isCurrent(dispute, decision.contextHash())) throw conflict("Decision is stale; review the current dispute");
        return dispute;
    }
    private Decision loadDecision(long jobId, int index, UUID id, String actor) {
        var rows = jdbc.query("SELECT id,reviewer_address,ruling,split_bps,reason,ruling_hash,chain_snapshot_sha256,context_sha256 FROM human_decisions WHERE id=? AND job_id=? AND milestone_index=?",
                (rs,n) -> new Decision(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),(Integer)rs.getObject(4),rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8)),id,jobId,index);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Human decision not found");
        var d=rows.get(0);
        if (!actor.equals(d.reviewer())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Only the approving reviewer may submit this decision");
        if (!HumanDecisionService.hashDecision(d.id(),jobId,index,d.reviewer(),d.ruling(),d.split(),d.reason()).equals(d.hash())) throw conflict("Human decision integrity check failed");
        return d;
    }
    private Stored find(long jobId, int index) {
        var rows = jdbc.query("SELECT id,job_id,milestone_index,decision_id,reviewer_address,state,tx_hash,signed_envelope FROM settlement_requests WHERE job_id=? AND milestone_index=? ORDER BY created_at DESC,id DESC LIMIT 1",
                (rs,n) -> new Stored(rs.getObject(1,UUID.class),rs.getLong(2),rs.getInt(3),rs.getObject(4,UUID.class),rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8)),jobId,index);
        return rows.isEmpty() ? null : rows.get(0);
    }
    private static void authorize(boolean scope) { if (!scope) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Arbiter scope required"); }
    private static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT,reason); }
}
