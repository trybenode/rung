package com.trybenode.rung.dispute;

import com.google.gson.Gson;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DisputeQueueService {
    private static final int PAGE_SIZE = 10;
    public record Item(long jobId, int index, String title, ArbitrationRecommendation recommendation, boolean recommendationStale) {}
    public record Page(List<Item> items, Long nextJobId, Integer nextIndex) {}
    private record Candidate(long jobId, int index, String title) {}
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    private final DisputeReviewService reviews;
    private final Gson gson = new Gson();
    private final String contract;
    public DisputeQueueService(JdbcTemplate jdbc, OnChainJobReader chain, DisputeReviewService reviews, @Value("${rung.stellar.contract-id:}") String contract) { this.jdbc = jdbc; this.chain = chain; this.reviews = reviews; this.contract=contract; }
    public Page open(String actor, boolean arbiterScope, long afterJobId, int afterIndex) {
        if (!arbiterScope) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Arbiter scope required");
        if (afterJobId < -1 || afterJobId > 0xffffffffL || afterIndex < -1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid queue cursor");
        List<Candidate> candidates = jdbc.query("SELECT candidates.job_id,candidates.milestone_index,COALESCE(j.title,'Metadata unavailable') FROM (SELECT job_id,milestone_index FROM milestone_metadata UNION SELECT job_id,milestone_index FROM contract_events WHERE contract_id=? AND event_name='dispute_raised' AND milestone_index IS NOT NULL) candidates LEFT JOIN job_metadata j ON j.on_chain_job_id=candidates.job_id WHERE candidates.job_id>? OR (candidates.job_id=? AND candidates.milestone_index>?) ORDER BY candidates.job_id,candidates.milestone_index LIMIT 11",
                (rs,n) -> new Candidate(rs.getLong(1),rs.getInt(2),rs.getString(3)), contract, afterJobId, afterJobId, afterIndex);
        var items = new ArrayList<Item>();
        int count = Math.min(candidates.size(), PAGE_SIZE);
        for (int i=0; i<count; i++) {
            var candidate = candidates.get(i);
            OnChainJobReader.Dispute dispute;
            try { dispute = chain.getDispute(candidate.jobId(), candidate.index()); }
            catch (ResponseStatusException e) { if (e.getStatusCode().value() == 409) continue; throw e; }
            if (actor.equals(dispute.job().client()) || actor.equals(dispute.job().freelancer())) continue;
            var latest = jdbc.query("SELECT recommendation_json,chain_snapshot_sha256,context_sha256 FROM arbitration_recommendations WHERE job_id=? AND milestone_index=? ORDER BY created_at DESC,id DESC LIMIT 1",
                    (rs,n) -> new String[]{rs.getString(1),rs.getString(2),rs.getString(3)}, candidate.jobId(), candidate.index());
            boolean stale = !latest.isEmpty() && (!DisputeFingerprint.of(dispute).equals(latest.get(0)[1]) || !reviews.isCurrent(dispute, latest.get(0)[2]));
            ArbitrationRecommendation rec = latest.isEmpty() || stale ? null : gson.fromJson(latest.get(0)[0], ArbitrationRecommendation.class);
            items.add(new Item(candidate.jobId(), candidate.index(), candidate.title(), rec, stale));
        }
        Candidate cursor = candidates.size() > PAGE_SIZE ? candidates.get(PAGE_SIZE - 1) : null;
        return new Page(List.copyOf(items), cursor == null ? null : cursor.jobId(), cursor == null ? null : cursor.index());
    }
}
