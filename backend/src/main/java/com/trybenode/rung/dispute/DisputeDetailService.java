package com.trybenode.rung.dispute;

import com.trybenode.rung.stellar.OnChainJobReader;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Reviewer-facing data; the agent's truncated context is not a substitute for this view. */
@Service
public class DisputeDetailService {
    public record Evidence(UUID id, String hash, String owner, String contentType, OffsetDateTime createdAt, boolean onChain, String downloadPath) {}
    public record Statement(String author, String text, OffsetDateTime createdAt) {}
    public record Metadata(String title, String description, String milestoneTitle, String acceptanceCriteria) {}
    public record Detail(OnChainJobReader.Dispute chain, Metadata metadata, List<Statement> statements,
                         List<Evidence> evidence, ArbitrationRecommendation recommendation, String recommendationStatus) {}
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    private final DisputeReviewService reviews;
    public DisputeDetailService(JdbcTemplate jdbc, OnChainJobReader chain, DisputeReviewService reviews) {
        this.jdbc=jdbc; this.chain=chain; this.reviews=reviews;
    }
    public Detail get(long jobId, int index, String actor, boolean scope) {
        if (!scope) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Arbiter scope required");
        var dispute=chain.getDispute(jobId,index);
        if (actor.equals(dispute.job().client()) || actor.equals(dispute.job().freelancer()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Conflicted reviewer");
        var metadata=jdbc.query("SELECT j.title,j.description,m.title,m.acceptance_criteria FROM job_metadata j JOIN milestone_metadata m ON m.job_id=j.on_chain_job_id WHERE j.on_chain_job_id=? AND m.milestone_index=?",
                (rs,n)->new Metadata(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4)),jobId,index);

        var statements=jdbc.query("SELECT DISTINCT ON (author_address) author_address,statement,created_at FROM dispute_statements WHERE job_id=? AND milestone_index=? AND author_address IN (?,?) ORDER BY author_address,id DESC",
                (rs,n)->new Statement(rs.getString(1),rs.getString(2),rs.getObject(3,OffsetDateTime.class)),jobId,index,dispute.job().client(),dispute.job().freelancer());
        var evidence=jdbc.query("SELECT id,sha256,uploaded_by,content_type,created_at FROM evidence_items WHERE job_id=? AND milestone_index=? AND uploaded_by IN (?,?) ORDER BY created_at,id",
                (rs,n)-> {
                    UUID id=rs.getObject(1,UUID.class); String hash=rs.getString(2); String owner=rs.getString(3);
                    boolean anchored=owner.equals(dispute.job().client()) ? dispute.clientEvidence().contains(hash)
                            : dispute.freelancerEvidence().contains(hash) || dispute.submissionHash().equals(hash);
                    return new Evidence(id,hash,owner,rs.getString(4),rs.getObject(5,OffsetDateTime.class),anchored,
                            "/jobs/"+jobId+"/milestones/"+index+"/evidence/"+id);
                },jobId,index,dispute.job().client(),dispute.job().freelancer());
        ArbitrationRecommendation recommendation=null; String state="NONE";
        try { recommendation=reviews.latest(jobId,index,actor,true); state="CURRENT"; }
        catch (ResponseStatusException e) {
            if (e.getStatusCode().value()==404) state="NONE";
            else if (e.getStatusCode().value()==409) state="STALE";
            else throw e;
        }
        return new Detail(dispute,metadata.isEmpty()?new Metadata("Metadata unavailable","","Milestone "+(index+1),"Acceptance criteria unavailable"):metadata.get(0),List.copyOf(statements),List.copyOf(evidence),recommendation,state);
    }
}
