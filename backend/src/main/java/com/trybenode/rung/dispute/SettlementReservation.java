package com.trybenode.rung.dispute;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Commits the outbox reservation while holding the same lock used to release a seal. */
@Service
public class SettlementReservation {
    private final JdbcTemplate jdbc;
    private final DisputeSealService seals;
    public SettlementReservation(JdbcTemplate jdbc, DisputeSealService seals) { this.jdbc=jdbc; this.seals=seals; }
    @Transactional
    public void reserve(UUID id, long job, int index, UUID decision, String actor, UUID lease) {
        seals.lockDecision(job,index,decision);
        jdbc.update("INSERT INTO settlement_requests (id,job_id,milestone_index,decision_id,reviewer_address,state,lease_id,lease_until) VALUES (?,?,?,?,?,'PREPARING',?,now()+interval '2 minutes')",id,job,index,decision,actor,lease);
    }
}
