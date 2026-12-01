package com.trybenode.rung.job;

import com.trybenode.rung.stellar.OnChainJobReader;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.ArrayList;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class JobMetadataService {
    public record Milestone(@NotBlank @Size(max=200) String title, @NotBlank @Size(max=10000) String acceptanceCriteria) {}
    public record Create(@NotNull @Min(0) @Max(4294967295L) Long onChainJobId,
                         @NotBlank @Size(max=200) String title, @NotBlank @Size(max=10000) String description,
                         @NotEmpty @Size(max=100) List<@NotNull @Valid Milestone> milestones) {}
    public record JobMetadata(long onChainJobId, String title, String description, List<Milestone> milestones) {}
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    public JobMetadataService(JdbcTemplate jdbc, OnChainJobReader chain) { this.jdbc = jdbc; this.chain = chain; }

    @Transactional
    public JobMetadata create(Create request, String actor) {
        var job = chain.getJob(request.onChainJobId());
        if (!job.client().equals(actor)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the on-chain client can create job metadata");
        if (job.milestoneCount() != request.milestones().size()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Milestone count does not match the contract");
        try {
            jdbc.update("INSERT INTO job_metadata (on_chain_job_id,title,description,created_by) VALUES (?,?,?,?)", request.onChainJobId(), request.title(), request.description(), actor);
        } catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, "Job metadata already exists"); }
        for (int i=0; i<request.milestones().size(); i++) {
            var m = request.milestones().get(i);
            jdbc.update("INSERT INTO milestone_metadata (job_id,milestone_index,title,acceptance_criteria) VALUES (?,?,?,?)", request.onChainJobId(), i, m.title(), m.acceptanceCriteria());
        }
        return new JobMetadata(request.onChainJobId(), request.title(), request.description(), List.copyOf(request.milestones()));
    }
    @Transactional(readOnly = true)
    public JobMetadata get(long id, String actor, boolean arbiterScope) {
        var chainJob = chain.getJob(id);
        if (!actor.equals(chainJob.client()) && !actor.equals(chainJob.freelancer()) && !arbiterScope)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a participant in this job");
        var rows = jdbc.query("SELECT title, description FROM job_metadata WHERE on_chain_job_id = ?", (rs, n) -> new String[]{rs.getString(1), rs.getString(2)}, id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Job metadata not found");
        var milestones = jdbc.query("SELECT title, acceptance_criteria FROM milestone_metadata WHERE job_id = ? ORDER BY milestone_index", (rs,n) -> new Milestone(rs.getString(1),rs.getString(2)), id);
        return new JobMetadata(id, rows.get(0)[0], rows.get(0)[1], new ArrayList<>(milestones));
    }
}
