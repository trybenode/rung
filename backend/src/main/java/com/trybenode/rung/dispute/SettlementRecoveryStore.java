package com.trybenode.rung.dispute;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Recovery transitions and their audit records commit together. */
@Service
public class SettlementRecoveryStore {
    private final JdbcTemplate jdbc;
    public SettlementRecoveryStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    @Transactional
    public boolean expirePreparation(UUID id,String actor) {
        int changed=jdbc.update("UPDATE settlement_requests SET state='FAILED',updated_at=now() WHERE id=? AND state='PREPARING' AND lease_id IS NOT NULL AND lease_until<now() AND signed_envelope IS NULL",id);
        if (changed==1) event(id,actor,"PREPARATION_EXPIRED");
        return changed==1;
    }
    @Transactional
    public boolean expireTransaction(UUID id,String hash,String actor) {
        int changed=jdbc.update("UPDATE settlement_requests SET state='FAILED',updated_at=now() WHERE id=? AND tx_hash=? AND state IN ('PREPARED','PENDING','UNKNOWN')",id,hash);
        if (changed==1) event(id,actor,"TRANSACTION_EXPIRED");
        return changed==1;
    }
    private void event(UUID id,String actor,String event) { jdbc.update("INSERT INTO settlement_recovery_events (settlement_id,actor_address,event) VALUES (?,?,?)",id,actor,event); }
}
