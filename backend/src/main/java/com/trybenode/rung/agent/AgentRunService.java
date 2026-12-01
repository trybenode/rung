package com.trybenode.rung.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** All run state changes and tool reads share the stop-generation database fence. */
@Service
public class AgentRunService {
    private record Control(long generation, boolean stopped) {}
    private record Run(long generation,String status,String actor,String hash,String context,OffsetDateTime claimed,long job,int index) {}
    public record Status(UUID runId,String status,OffsetDateTime createdAt,OffsetDateTime updatedAt) {}
    private final JdbcTemplate jdbc;
    public AgentRunService(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    private Control lockControl() {
        return jdbc.queryForObject("SELECT generation,stopped FROM agent_control WHERE id=1 FOR UPDATE",(rs,n)->new Control(rs.getLong(1),rs.getBoolean(2)));
    }
    @Transactional
    public UUID begin(long job,int index,String actor,String context,String manifestHash) {
        Control c=lockControl(); if (c==null || c.stopped()) throw conflict("Agent is stopped");
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO agent_runs (id,job_id,milestone_index,requested_by,generation,status,manifest_sha256,context_json) VALUES (?,?,?,?,?,'RUNNING',?,?)",id,job,index,actor,c.generation(),manifestHash,context);
        event(id,actor,"STARTED"); return id;
    }
    @Transactional
    public void claim(UUID id,String hash) {
        Run run=allowed(id,hash);
        if (run.claimed()!=null) throw conflict("Agent run already claimed");
        int updated=jdbc.update("UPDATE agent_runs SET claimed_at=now(),updated_at=now() WHERE id=? AND claimed_at IS NULL AND status='RUNNING'",id);
        if (updated!=1) throw conflict("Agent run already claimed");
        event(id,run.actor(),"CLAIMED");
    }
    @Transactional
    public void check(UUID id,String hash) { allowed(id,hash); }
    @Transactional
    public JsonObject evidence(UUID id,String hash,String evidenceHash) {
        Run run=allowed(id,hash);
        if (run.claimed()==null || evidenceHash==null || !evidenceHash.matches("[0-9a-f]{64}")) throw conflict("Evidence is unavailable");
        JsonObject context=JsonParser.parseString(run.context()).getAsJsonObject();
        for (String section: List.of("submission","clientCase","freelancerCase")) {
            var parent=context.getAsJsonObject(section); if (parent==null || !parent.has("evidenceItems")) continue;
            for (var element:parent.getAsJsonArray("evidenceItems")) {
                var item=element.getAsJsonObject();
                if (item.has("sha256") && evidenceHash.equals(item.get("sha256").getAsString()) && item.has("text")) {
                    JsonObject result=new JsonObject(); result.addProperty("sha256",evidenceHash); result.addProperty("text",item.get("text").getAsString());
                    event(id,run.actor(),"EVIDENCE_READ"); return result;
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Authorized evidence not found");
    }
    @Transactional
    public void complete(UUID id,long job,int index,String actor,String contextHash,String chainHash,String context,String recommendation) {
        Control c=lockControl(); Run run=run(id);
        if (c==null || c.stopped() || run==null || run.generation()!=c.generation() || !"RUNNING".equals(run.status()) || !actor.equals(run.actor()) || job!=run.job() || index!=run.index()) throw conflict("Agent run was stopped");
        jdbc.update("INSERT INTO arbitration_recommendations (id,job_id,milestone_index,requested_by,context_sha256,chain_snapshot_sha256,context_json,recommendation_json) VALUES (?,?,?,?,?,?,?,?)",UUID.randomUUID(),job,index,actor,contextHash,chainHash,context,recommendation);
        jdbc.update("UPDATE agent_runs SET status='COMPLETED',context_json='{}',updated_at=now() WHERE id=?",id); event(id,actor,"COMPLETED");
    }
    @Transactional
    public void fail(UUID id,String actor) {
        lockControl();
        int changed=jdbc.update("UPDATE agent_runs SET status='FAILED',context_json='{}',updated_at=now() WHERE id=? AND status='RUNNING'",id);
        if (changed==1) event(id,actor,"FAILED");
    }
    @Transactional
    public void stop(String actor) {
        lockControl(); jdbc.update("UPDATE agent_control SET stopped=true,generation=generation+1 WHERE id=1");
        jdbc.update("UPDATE agent_runs SET status='STOPPED',context_json='{}',updated_at=now() WHERE status='RUNNING'"); event(null,actor,"STOPPED");
    }
    @Transactional
    public void resume(String actor) { lockControl(); jdbc.update("UPDATE agent_control SET stopped=false,generation=generation+1 WHERE id=1"); event(null,actor,"RESUMED"); }
    public Status status(UUID id,String actor) {
        var rows=jdbc.query("SELECT status,created_at,updated_at FROM agent_runs WHERE id=? AND requested_by=?",(rs,n)->new Status(id,rs.getString(1),rs.getObject(2,OffsetDateTime.class),rs.getObject(3,OffsetDateTime.class)),id,actor);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Run not found"); return rows.get(0);
    }
    private Run allowed(UUID id,String hash) {
        Control c=lockControl(); Run run=run(id);
        if(c==null || c.stopped() || run==null || run.generation()!=c.generation() || !"RUNNING".equals(run.status()) || !run.hash().equals(hash)) throw conflict("Agent run is unavailable");
        return run;
    }
    private Run run(UUID id) {
        var rows=jdbc.query("SELECT generation,status,requested_by,manifest_sha256,context_json,claimed_at,job_id,milestone_index FROM agent_runs WHERE id=?",(rs,n)->new Run(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getObject(6,OffsetDateTime.class),rs.getLong(7),rs.getInt(8)),id);
        return rows.isEmpty()?null:rows.get(0);
    }
    private void event(UUID id,String actor,String event) { jdbc.update("INSERT INTO agent_run_events (run_id,actor_address,event) VALUES (?,?,?)",id,actor,event); }
    private static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT,reason); }
}
