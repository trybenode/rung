package com.trybenode.rung.reputation;

import com.trybenode.rung.stellar.ContractEventIndex;
import com.trybenode.rung.stellar.ContractEvents;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.StrKey;

/** Calculates reputation only from a complete, current event index and reviewed identities. */
@Service
public class ReputationService {
    record Release(String name,Integer index,String ruling,OffsetDateTime at) {}
    private final JdbcTemplate jdbc;
    private final ContractEventIndex index;
    private final ContractEvents events;
    private final OnChainJobReader chain;
    private final ReputationPolicy policy;
    private final String contract,minimumConfig;
    public ReputationService(JdbcTemplate jdbc,ContractEventIndex index,ContractEvents events,OnChainJobReader chain,ReputationPolicy policy,
                             @Value("${rung.stellar.contract-id:}") String contract,
                             @Value("${rung.reputation.token-minimums:}") String minimumConfig) {
        this.jdbc=jdbc; this.index=index; this.events=events; this.chain=chain; this.policy=policy; this.contract=contract; this.minimumConfig=minimumConfig;
    }
    @Transactional(readOnly=true)
    public ReputationPolicy.Result evaluate(String wallet) { return calculate(wallet); }
    @Transactional
    public ReputationPolicy.Result recompute(String wallet) {
        if (!StrKey.isValidEd25519PublicKey(wallet)) throw bad();
        // Serialize with profile changes and subject erasure during the calculation.
        jdbc.query("SELECT wallet FROM identity_profiles ORDER BY wallet FOR SHARE",rs -> {});
        var result=calculate(wallet);
        if (result.canPromote()) jdbc.update("UPDATE freelancer_profiles SET tier=?,completed_jobs=? WHERE address=? AND tier_origin='AUTOMATIC'",
                title(result.tier()),result.eligibleJobs(),wallet);
        return result;
    }
    public List<String> automaticProfiles() {
        var profiles=jdbc.query("SELECT address FROM freelancer_profiles WHERE tier_origin='AUTOMATIC' ORDER BY address LIMIT 501",(rs,n)->rs.getString(1));
        if (profiles.size()>500) throw unavailable();
        return profiles;
    }
    private ReputationPolicy.Result calculate(String wallet) {
        if (!StrKey.isValidEd25519PublicKey(wallet)) throw bad();
        Map<String,BigInteger> minimums=minimums();
        var state=index.status(); var bounds=events.bounds();
        if (!"CURRENT".equals(state.state()) || state.coveredThrough()==null || state.coveredThrough()<bounds.latestLedger()-3)
            return unavailableResult("Event history is incomplete or out of date");
        var identities=jdbc.query("SELECT document_fingerprint FROM identity_profiles WHERE wallet=? AND document_reviewed=true AND document_fingerprint IS NOT NULL",(rs,n)->rs.getString(1),wallet);
        if (identities.isEmpty()) return unavailableResult("A current document review is required");
        String freelancerIdentity=identities.get(0);
        var jobIds=jdbc.query("SELECT DISTINCT job_id FROM contract_events WHERE contract_id=? AND event_name='job_created' ORDER BY job_id LIMIT 501",(rs,n)->rs.getLong(1),contract);
        if (jobIds.size()>500) return unavailableResult("Event history exceeds the MVP processing limit");
        var jobs=new ArrayList<ReputationPolicy.Job>();
        for (long id:jobIds) {
            var job=chain.getJobView(id);
            if (!"Completed".equals(job.status())) continue;
            var releases=jdbc.query("SELECT event_name,milestone_index,ruling,closed_at FROM contract_events WHERE contract_id=? AND job_id=? AND event_name IN ('milestone_released','auto_released','dispute_resolved','arbiter_timed_out') ORDER BY ledger,event_id",
                    (rs,n)->new Release(rs.getString(1),rs.getObject(2,Integer.class),rs.getString(3),rs.getObject(4,OffsetDateTime.class)),contract,id);
            OffsetDateTime completed=completion(job,releases);
            if (completed==null) {
                if (!job.milestones().isEmpty() && job.milestones().stream().allMatch(m->"Released".equals(m.status())))
                    return unavailableResult("Release event history is incomplete");
                continue;
            }
            String worker=identityAt(job.freelancer(),completed); String client=identityAt(job.client(),completed);
            jobs.add(new ReputationPolicy.Job(id,worker,client,worker!=null && client!=null,job.token(),new BigInteger(job.total()),true,true));
        }
        var finalState=index.status(); var finalBounds=events.bounds();
        if (!"CURRENT".equals(finalState.state()) || finalState.coveredThrough()==null || finalState.coveredThrough()<finalBounds.latestLedger()-3)
            return unavailableResult("Event history changed or became stale during calculation");
        return policy.evaluate(freelancerIdentity,jobs,minimums,true);
    }
    private String identityAt(String wallet,OffsetDateTime time) {
        var rows=jdbc.query("SELECT document_fingerprint FROM identity_review_periods WHERE wallet=? AND valid_from<=? AND (valid_to IS NULL OR valid_to>?) ORDER BY valid_from DESC LIMIT 1",(rs,n)->rs.getString(1),wallet,time,time);
        return rows.isEmpty()?null:rows.get(0);
    }
    static OffsetDateTime completion(OnChainJobReader.JobView job,List<Release> events) {
        if (job.milestones().isEmpty() || job.milestones().stream().anyMatch(m->!"Released".equals(m.status()))) return null;
        Map<Integer,OffsetDateTime> released=new HashMap<>();
        for (Release e:events) {
            if (e.index()==null || e.index()<0 || e.index()>=job.milestones().size() || e.at()==null) return null;
            if (!List.of("milestone_released","auto_released").contains(e.name()) && !("dispute_resolved".equals(e.name()) && "ToFreelancer".equals(e.ruling()))) return null;
            if (released.putIfAbsent(e.index(),e.at())!=null) return null;
        }
        if (released.size()!=job.milestones().size()) return null;
        return released.values().stream().max(OffsetDateTime::compareTo).orElse(null);
    }
    private Map<String,BigInteger> minimums() {
        var result=new HashMap<String,BigInteger>();
        if (minimumConfig.isBlank()) throw unavailable();
        try {
            for (String entry:minimumConfig.split(",")) {
                String[] pair=entry.trim().split("=",-1);
                if (pair.length!=2 || !StrKey.isValidContract(pair[0]) || !pair[1].matches("[0-9]+")) throw new IllegalArgumentException();
                BigInteger amount=new BigInteger(pair[1]);
                if (amount.signum()<=0 || result.putIfAbsent(pair[0],amount)!=null) throw new IllegalArgumentException();
            }
            return Map.copyOf(result);
        } catch (IllegalArgumentException e) { throw unavailable(); }
    }
    private static String title(ReputationPolicy.Tier tier) { return switch(tier) { case NEW->"New"; case EARLY->"Early"; case ESTABLISHED->"Established"; case TOP->"Top"; }; }
    private static ReputationPolicy.Result unavailableResult(String reason) { return new ReputationPolicy.Result(false,ReputationPolicy.Tier.NEW,0,0,reason); }
    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid wallet address"); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Reputation configuration is unavailable"); }
}
