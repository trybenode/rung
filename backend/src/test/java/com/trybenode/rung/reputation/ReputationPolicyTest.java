package com.trybenode.rung.reputation;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReputationPolicyTest {
    private final ReputationPolicy policy=new ReputationPolicy();
    private final Map<String,BigInteger> minimums=Map.of("token",BigInteger.valueOf(100));
    private ReputationPolicy.Job job(long id,String client) {
        return new ReputationPolicy.Job(id,"worker",client,true,"token",BigInteger.valueOf(100),true,true);
    }
    @Test void promotionThresholdsAndRepeatClientCap() {
        var jobs=new ArrayList<ReputationPolicy.Job>();
        for(int i=0;i<10;i++) jobs.add(job(i,"client"+(i/2)));
        assertEquals(ReputationPolicy.Tier.EARLY,policy.evaluate("worker",jobs.subList(0,2),minimums,true).tier());
        assertEquals(ReputationPolicy.Tier.ESTABLISHED,policy.evaluate("worker",jobs.subList(0,5),minimums,true).tier());
        assertEquals(ReputationPolicy.Tier.TOP,policy.evaluate("worker",jobs,minimums,true).tier());
        jobs.add(job(11,"client0"));
        assertEquals(10,policy.evaluate("worker",jobs,minimums,true).eligibleJobs());
    }
    @Test void noCreditForMissingPolicySelfDealingTinyOrSplit() {
        var jobs=List.of(job(1,"worker"),
                new ReputationPolicy.Job(2,"worker","c2",true,"unknown",BigInteger.valueOf(100),true,true),
                new ReputationPolicy.Job(3,"worker","c3",true,"token",BigInteger.valueOf(99),true,true),
                new ReputationPolicy.Job(4,"worker","c4",true,"token",BigInteger.valueOf(100),false,true),
                new ReputationPolicy.Job(5,"worker","c5",false,"token",BigInteger.valueOf(100),true,true));
        assertEquals(0,policy.evaluate("worker",jobs,minimums,true).eligibleJobs());
    }
    @Test void duplicateEventsOrCoverageGapsFailClosed() {
        assertFalse(policy.evaluate("worker",List.of(job(1,"c"),job(1,"d")),minimums,true).canPromote());
        assertFalse(policy.evaluate("worker",List.of(job(1,"c")),minimums,false).canPromote());
    }
}
