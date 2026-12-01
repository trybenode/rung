package com.trybenode.rung.dispute;

import com.trybenode.rung.stellar.OnChainJobReader;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Exposes human ruling rationale to the two parties, without reviewer-only material. */
@Service
public class PublicDecisionService {
    public record Decision(int milestoneIndex, String ruling, Integer splitBpsToFreelancer,
                           String reason, String settlementStatus, OffsetDateTime decidedAt) {}

    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;

    public PublicDecisionService(JdbcTemplate jdbc, OnChainJobReader chain) {
        this.jdbc = jdbc;
        this.chain = chain;
    }

    public List<Decision> list(long jobId, String actor) {
        var job = chain.getJob(jobId);
        if (!actor.equals(job.client()) && !actor.equals(job.freelancer()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only this job's client and freelancer can view arbiter decisions.");
        return jdbc.query("""
                SELECT DISTINCT ON (d.milestone_index)
                    d.milestone_index,d.ruling,d.split_bps,d.reason,
                    COALESCE(s.state,'RECORDED_NOT_SUBMITTED'),d.created_at
                FROM human_decisions d
                LEFT JOIN settlement_requests s ON s.decision_id=d.id
                WHERE d.job_id=?
                ORDER BY d.milestone_index,d.created_at DESC,d.id DESC
                """,
                (rs, row) -> new Decision(rs.getInt(1), rs.getString(2), (Integer) rs.getObject(3),
                        rs.getString(4), rs.getString(5), rs.getObject(6, OffsetDateTime.class)),
                jobId);
    }
}
