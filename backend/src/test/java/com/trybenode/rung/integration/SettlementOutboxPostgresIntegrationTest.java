package com.trybenode.rung.integration;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Requires an empty isolated test database. No transaction is sent to Stellar. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="RUNG_INTEGRATION_TEST", matches="true")
class SettlementOutboxPostgresIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Test void databasePermitsOnlyOneActiveSettlementAcrossJobs() throws Exception {
        long first = 1 + java.util.concurrent.ThreadLocalRandom.current().nextLong(2_000_000_000L);
        long second = first + 2_000_000_000L;
        UUID decisionA=UUID.randomUUID(), decisionB=UUID.randomUUID(), requestA=UUID.randomUUID(), requestB=UUID.randomUUID();
        var ownedJobs = new ArrayList<Long>();
        try {
            for (long id : new long[]{first,second}) {
                jdbc.update("INSERT INTO job_metadata (on_chain_job_id,title,description,created_by) VALUES (?,?,?,?)",id,"test","test","test");
                ownedJobs.add(id);
                jdbc.update("INSERT INTO milestone_metadata (job_id,milestone_index,title,acceptance_criteria) VALUES (?,0,?,?)",id,"test","test");
            }
            for (var entry : java.util.Map.of(decisionA,first,decisionB,second).entrySet())
                jdbc.update("INSERT INTO human_decisions (id,job_id,milestone_index,reviewer_address,ruling,reason,ruling_hash,chain_snapshot_sha256,context_sha256) VALUES (?,?,0,?,'ToClient',?,?,?,?)",
                        entry.getKey(),entry.getValue(),"test-reviewer","test","a".repeat(64),"b".repeat(64),"c".repeat(64));
            var start = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(2);
            try {
                var tasks = new ArrayList<java.util.concurrent.Future<Boolean>>();
                tasks.add(pool.submit(() -> insert(start,requestA,decisionA,first)));
                tasks.add(pool.submit(() -> insert(start,requestB,decisionB,second)));
                start.countDown(); int success=0; for (var task:tasks) if (task.get()) success++;
                assertEquals(1,success);
            } finally { pool.shutdownNow(); }
        } finally {
            jdbc.update("DELETE FROM settlement_requests WHERE id IN (?,?)",requestA,requestB);
            jdbc.update("DELETE FROM human_decisions WHERE id IN (?,?)",decisionA,decisionB);
            for (long id : ownedJobs) {
                jdbc.update("DELETE FROM milestone_metadata WHERE job_id=?",id);
                jdbc.update("DELETE FROM job_metadata WHERE on_chain_job_id=?",id);
            }
        }
    }
    private boolean insert(CountDownLatch start, UUID request, UUID decision, long jobId) throws InterruptedException {
        start.await();
        try {
            jdbc.update("INSERT INTO settlement_requests (id,job_id,milestone_index,decision_id,reviewer_address,state) VALUES (?,?,0,?,?,'PREPARING')",request,jobId,decision,"test-reviewer");
            return true;
        } catch (DuplicateKeyException expected) { return false; }
    }
}
