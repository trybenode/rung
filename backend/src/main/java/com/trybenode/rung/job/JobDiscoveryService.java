package com.trybenode.rung.job;

import com.trybenode.rung.stellar.ContractEventIndex;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Discovers candidates from indexed events, then checks live on-chain participation. */
@Service
public class JobDiscoveryService {
    public record Item(long jobId,String title,String status) {}
    public record Page(List<Item> items,Long nextJobId,String indexState) {}
    private record Candidate(long id,String title) {}
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    private final ContractEventIndex index;
    private final String contract;
    public JobDiscoveryService(JdbcTemplate jdbc,OnChainJobReader chain,ContractEventIndex index,@Value("${rung.stellar.contract-id:}") String contract) {
        this.jdbc=jdbc; this.chain=chain; this.index=index; this.contract=contract;
    }
    public Page list(String actor,long after) {
        if (after<0 || after>0xffffffffL) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid job cursor");
        var candidates=jdbc.query("SELECT e.job_id,j.title FROM contract_events e LEFT JOIN job_metadata j ON j.on_chain_job_id=e.job_id WHERE e.contract_id=? AND e.event_name='job_created' AND e.job_id>? ORDER BY e.job_id LIMIT 21",
                (rs,n)->new Candidate(rs.getLong(1),rs.getString(2)),contract,after);
        var items=new ArrayList<Item>(); int count=Math.min(candidates.size(),20);
        for (int i=0;i<count;i++) {
            var candidate=candidates.get(i); var job=chain.getJobView(candidate.id());
            if (actor.equals(job.client()) || actor.equals(job.freelancer())) items.add(new Item(candidate.id(),candidate.title(),job.status()));
        }
        return new Page(List.copyOf(items),candidates.size()>20?candidates.get(19).id():null,index.status().state());
    }
}
