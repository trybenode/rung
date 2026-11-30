package com.trybenode.rung.integration;

import com.trybenode.rung.service.WalletAuthService;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.KeyPair;
import static org.junit.jupiter.api.Assertions.*;

/** Run only against an isolated PostgreSQL database: Flyway applies application migrations. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="RUNG_INTEGRATION_TEST", matches="true")
class WalletAuthPostgresIntegrationTest {
    @Autowired WalletAuthService auth;
    @Autowired JdbcTemplate jdbc;
    private final List<UUID> created = new ArrayList<>();
    @AfterEach void cleanup() {
        for (UUID id : created) jdbc.update("DELETE FROM auth_challenges WHERE id=?", id);
    }
    @Test void expiredChallengeIsRejectedByDatabaseClock() {
        var wallet = KeyPair.random();
        var challenge = auth.createChallenge(wallet.getAccountId()); created.add(challenge.challengeId());
        jdbc.update("UPDATE auth_challenges SET expire_at=now()-interval '1 second' WHERE id=?",challenge.challengeId());
        String signature = Base64.getEncoder().encodeToString(wallet.signMessage(challenge.message()));
        assertEquals(401,assertThrows(ResponseStatusException.class,() -> auth.verifyAndIssue(challenge.challengeId(),wallet.getAccountId(),challenge.message(),signature)).getStatusCode().value());
    }
    @Test void onlyOneConcurrentSignatureConsumesARealChallenge() throws Exception {
        var wallet = KeyPair.random();
        var challenge = auth.createChallenge(wallet.getAccountId()); created.add(challenge.challengeId());
        String signature = Base64.getEncoder().encodeToString(wallet.signMessage(challenge.message()));
        var pool = Executors.newFixedThreadPool(8);
        try {
            var start = new CountDownLatch(1); var tasks = new ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i=0;i<8;i++) tasks.add(pool.submit(() -> {
                start.await();
                try { auth.verifyAndIssue(challenge.challengeId(),wallet.getAccountId(),challenge.message(),signature); return true; }
                catch (ResponseStatusException e) { return false; }
            }));
            start.countDown(); int successes=0; for (var task:tasks) if (task.get()) successes++;
            assertEquals(1,successes);
            assertTrue(Boolean.TRUE.equals(jdbc.queryForObject("SELECT consumed_at IS NOT NULL FROM auth_challenges WHERE id=?",Boolean.class,challenge.challengeId())));
        } finally { pool.shutdownNow(); }
    }
}
