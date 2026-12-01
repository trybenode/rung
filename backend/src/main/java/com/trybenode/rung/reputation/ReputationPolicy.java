package com.trybenode.rung.reputation;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Pure policy; only trusted, confirmed chain facts may be passed by the event processor. */
@Component
public class ReputationPolicy {
    public enum Tier { NEW, EARLY, ESTABLISHED, TOP }
    public record Job(long jobId, String freelancerIdentity, String clientIdentity, boolean bothReviewedAtCompletion,
                      String token, BigInteger total, boolean fullyReleased, boolean confirmed) {}
    public record Result(boolean canPromote, Tier tier, int eligibleJobs, int distinctClients, String reason) {}
    public Result evaluate(String freelancerIdentity, List<Job> jobs, Map<String,BigInteger> tokenMinimums, boolean completeCoverage) {
        if (freelancerIdentity==null || freelancerIdentity.isBlank() || jobs==null || tokenMinimums==null || !completeCoverage) return new Result(false,Tier.NEW,0,0,"Incomplete event coverage");
        var ordered=new ArrayList<>(jobs);
        if (ordered.stream().anyMatch(java.util.Objects::isNull)) return new Result(false,Tier.NEW,0,0,"Invalid event data");
        ordered.sort(Comparator.comparingLong(Job::jobId));
        Set<Long> seen=new HashSet<>(); Map<String,Integer> clientCounts=new HashMap<>(); int count=0;
        for (Job job:ordered) {
            if (!seen.add(job.jobId())) return new Result(false,Tier.NEW,0,0,"Duplicate job evidence");
            if (!job.confirmed() || !job.bothReviewedAtCompletion() || !job.fullyReleased()
                    || job.freelancerIdentity()==null || job.clientIdentity()==null || job.token()==null || job.total()==null
                    || !freelancerIdentity.equals(job.freelancerIdentity()) || job.freelancerIdentity().equals(job.clientIdentity())) continue;
            BigInteger minimum=tokenMinimums.get(job.token());
            if (minimum==null || minimum.signum()<=0 || job.total().compareTo(minimum)<0) continue;
            int previous=clientCounts.getOrDefault(job.clientIdentity(),0);
            if (previous>=2) continue;
            clientCounts.put(job.clientIdentity(),previous+1); count++;
        }
        Tier tier=count>=10?Tier.TOP:count>=5?Tier.ESTABLISHED:count>=2?Tier.EARLY:Tier.NEW;
        return new Result(true,tier,count,clientCounts.size(),"Document-reviewed assurance; identity authenticity is not proven");
    }
}
