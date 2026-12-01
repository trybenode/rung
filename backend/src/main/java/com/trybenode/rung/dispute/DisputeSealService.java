package com.trybenode.rung.dispute;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Serializes changes to the off-chain snapshot with approval and settlement reservation. */
@Service
public class DisputeSealService {
    private final JdbcTemplate jdbc;
    public DisputeSealService(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    @Transactional(propagation=Propagation.MANDATORY)
    public void lockOpen(long job, int index) {
        jdbc.update("INSERT INTO dispute_review_seals (job_id,milestone_index) VALUES (?,?) ON CONFLICT DO NOTHING",job,index);
        Boolean sealed=jdbc.queryForObject("SELECT sealed FROM dispute_review_seals WHERE job_id=? AND milestone_index=? FOR UPDATE",Boolean.class,job,index);
        if (Boolean.TRUE.equals(sealed)) throw conflict("Dispute review is sealed");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void seal(long job, int index, UUID decision, String actor) {
        int changed=jdbc.update("UPDATE dispute_review_seals SET sealed=true,decision_id=?,updated_at=now() WHERE job_id=? AND milestone_index=? AND sealed=false",decision,job,index);
        if (changed!=1) throw conflict("Dispute review is already sealed");
        jdbc.update("INSERT INTO dispute_seal_events (job_id,milestone_index,actor_address,event) VALUES (?,?,?,'SEALED')",job,index,actor);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void lockDecision(long job, int index, UUID decision) {
        var rows=jdbc.query("SELECT decision_id FROM dispute_review_seals WHERE job_id=? AND milestone_index=? AND sealed=true FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),job,index);
        if (rows.isEmpty() || !decision.equals(rows.get(0))) throw conflict("Decision is not the sealed review");
    }
    @Transactional
    public void release(long job, int index, String actor) {
        var rows=jdbc.query("SELECT decision_id FROM dispute_review_seals WHERE job_id=? AND milestone_index=? AND sealed=true FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),job,index);
        if (rows.isEmpty()) throw conflict("Dispute review is not sealed");
        Boolean active=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM settlement_requests WHERE job_id=? AND milestone_index=? AND state IN ('PREPARING','PREPARED','PENDING','UNKNOWN'))",Boolean.class,job,index);
        if (Boolean.TRUE.equals(active)) throw conflict("An active settlement must be reconciled first");
        jdbc.update("UPDATE dispute_review_seals SET sealed=false,decision_id=NULL,updated_at=now() WHERE job_id=? AND milestone_index=?",job,index);
        jdbc.update("INSERT INTO dispute_seal_events (job_id,milestone_index,actor_address,event) VALUES (?,?,?,'RELEASED')",job,index,actor);
    }
    private static ResponseStatusException conflict(String text) { return new ResponseStatusException(HttpStatus.CONFLICT,text); }
}
