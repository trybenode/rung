package com.trybenode.rung.integration;

import com.trybenode.rung.reputation.ReputationPolicy;
import com.trybenode.rung.reputation.ReputationService;
import com.trybenode.rung.stellar.ContractEventIndex;
import com.trybenode.rung.stellar.ContractEvents;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.stellar.sdk.KeyPair;
import org.stellar.sdk.scval.Scv;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={
        "rung.stellar.contract-id=CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSC",
        "rung.stellar.deployment-ledger=100",
        "rung.reputation.token-minimums=CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSC=1"})
@EnabledIfEnvironmentVariable(named="RUNG_INTEGRATION_TEST",matches="true")
@Transactional
class ReputationIndexPostgresIntegrationTest {
    private static final String CONTRACT="CDLZFC3SYJYDZT7K67VZ75HPJVIEUVNIXF47ZG2FB2RMQQVU2HHGCYSC";
    @Autowired JdbcTemplate jdbc;
    @Autowired ContractEventIndex index;
    @Autowired ReputationService reputation;
    @MockitoBean ContractEvents source;
    @MockitoBean OnChainJobReader chain;

    @Test void indexesConfirmedJobsAndBlocksPromotionAfterRetentionGap() throws Exception {
        String worker=KeyPair.random().getAccountId(), client=KeyPair.random().getAccountId(), arbiter=KeyPair.random().getAccountId();
        String workerId="a".repeat(64),clientId="b".repeat(64);
        for (var pair:Map.of(worker,workerId,client,clientId).entrySet()) {
            jdbc.update("INSERT INTO identity_profiles(wallet,document_reviewed,document_fingerprint) VALUES (?,true,?)",pair.getKey(),pair.getValue());
            jdbc.update("INSERT INTO identity_review_periods(wallet,document_fingerprint,valid_from) VALUES (?,?,now()-interval '1 day')",pair.getKey(),pair.getValue());
        }
        jdbc.update("INSERT INTO freelancer_profiles(address) VALUES (?)",worker);
        var completed=OffsetDateTime.now().minusMinutes(1).withNano(0);
        String created=Scv.toMap(Map.of(Scv.toSymbol("total"),Scv.toInt128(BigInteger.valueOf(100)))).toXdrBase64();
        String released=Scv.toMap(Map.of(Scv.toSymbol("index"),Scv.toUint32(0))).toXdrBase64();
        var items=List.of(event("1",101,completed,"job_created",1,created),event("2",102,completed,"milestone_released",1,released),
                event("3",103,completed,"job_created",2,created),event("4",105,completed,"auto_released",2,released));
        when(source.bounds()).thenReturn(new ContractEvents.Bounds(100,105));
        when(source.list(eq(100L),isNull())).thenReturn(new ContractEvents.Page(items,"cursor",105,100,4));
        when(chain.getJobView(anyLong())).thenAnswer(inv->new OnChainJobReader.JobView(inv.getArgument(0),client,worker,arbiter,CONTRACT,"100","Completed",null,
                List.of(new OnChainJobReader.MilestoneView("100","Released","0".repeat(64),0)),0));
        assertEquals("CURRENT",index.sync().state());
        when(source.list(eq(105L),isNull())).thenReturn(new ContractEvents.Page(List.of(items.get(3)),"cursor",105,100,1));
        assertEquals("CURRENT",index.sync().state());
        assertEquals(4,jdbc.queryForObject("SELECT count(*) FROM contract_events WHERE contract_id=?",Integer.class,CONTRACT));
        var result=reputation.recompute(worker);
        assertTrue(result.canPromote()); assertEquals(2,result.eligibleJobs()); assertEquals(ReputationPolicy.Tier.EARLY,result.tier());
        assertEquals("Early",jdbc.queryForObject("SELECT tier FROM freelancer_profiles WHERE address=?",String.class,worker));
        jdbc.update("UPDATE freelancer_profiles SET tier='Top',tier_origin='MANUAL' WHERE address=?",worker);
        assertTrue(reputation.recompute(worker).canPromote());
        assertEquals("Top",jdbc.queryForObject("SELECT tier FROM freelancer_profiles WHERE address=?",String.class,worker));
        when(source.bounds()).thenReturn(new ContractEvents.Bounds(106,110));
        assertEquals("GAP",index.sync().state());
        assertFalse(reputation.recompute(worker).canPromote());
        assertEquals("Top",jdbc.queryForObject("SELECT tier FROM freelancer_profiles WHERE address=?",String.class,worker));
    }
    private static ContractEvents.Event event(String id,long ledger,OffsetDateTime at,String name,long job,String value) {
        return new ContractEvents.Event(id,ledger,at.toString(),"a".repeat(64),name,job,List.of(),value);
    }
}
