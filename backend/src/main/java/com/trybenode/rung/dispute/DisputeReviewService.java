package com.trybenode.rung.dispute;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.trybenode.rung.arbitration.ArbitrationEngine;
import com.trybenode.rung.agent.AgentRunService;
import com.trybenode.rung.agent.AgentTokenService;
import com.trybenode.rung.stellar.OnChainJobReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DisputeReviewService {
    private static final int MAX_FILE_CHARS = 1000;
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    private final ArbitrationEngine engine;
    private final DisputeSealService seals;
    private final AgentRunService runs;
    private final Gson gson = new Gson();
    public DisputeReviewService(JdbcTemplate jdbc, OnChainJobReader chain, ArbitrationEngine engine, DisputeSealService seals, AgentRunService runs) {
        this.jdbc = jdbc; this.chain = chain; this.engine = engine; this.seals = seals; this.runs = runs;
    }
    @Transactional
    public void addStatement(long jobId, int index, String actor, String statement) {
        var dispute = chain.getDispute(jobId, index);
        if (!actor.equals(dispute.job().client()) && !actor.equals(dispute.job().freelancer())) throw forbidden();
        requireMetadata(jobId, index);
        seals.lockOpen(jobId,index);
        jdbc.update("INSERT INTO dispute_statements (job_id,milestone_index,author_address,statement) VALUES (?,?,?,?)", jobId, index, actor, statement);
    }
    public ArbitrationRecommendation analyze(long jobId, int index, String actor, boolean arbiterScope) {
        var dispute = chain.getDispute(jobId, index);
        requireArbiter(dispute, actor, arbiterScope);
        String[] metadata = requireMetadata(jobId, index);
        List<String> flags = new ArrayList<>();
        Set<String> visibleHashes = new HashSet<>();
        JsonObject context = buildContext(dispute, metadata, flags, visibleHashes);
        String serialized=context.toString();
        JsonObject manifest=context.deepCopy();
        for (String section : List.of("submission","clientCase","freelancerCase")) {
            var part=manifest.getAsJsonObject(section);
            if (part!=null && part.has("evidenceItems")) for (var item:part.getAsJsonArray("evidenceItems")) item.getAsJsonObject().remove("text");
        }
        UUID run=runs.begin(jobId,index,actor,serialized,AgentTokenService.hash(manifest.toString()));
        try {
            var recommendation=engine.analyze(manifest,visibleHashes,flags,run);
            var current=chain.getDispute(jobId,index);
            requireArbiter(current,actor,arbiterScope);
            if (!current.equals(dispute)) throw new ResponseStatusException(HttpStatus.CONFLICT,"On-chain evidence changed during analysis");
            String contextHash=sha256(serialized.getBytes(StandardCharsets.UTF_8));
            if (!isCurrent(current,contextHash)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Dispute information changed during analysis");
            runs.complete(run,jobId,index,actor,contextHash,DisputeFingerprint.of(dispute),serialized,gson.toJson(recommendation));
            return recommendation;
        } catch (RuntimeException e) { runs.fail(run,actor); throw e; }
    }
    @Transactional(readOnly = true)
    public ArbitrationRecommendation latest(long jobId, int index, String actor, boolean arbiterScope) {
        var dispute = chain.getDispute(jobId, index);
        requireArbiter(dispute, actor, arbiterScope);
        var rows = jdbc.query("SELECT recommendation_json,chain_snapshot_sha256,context_sha256 FROM arbitration_recommendations WHERE job_id=? AND milestone_index=? ORDER BY created_at DESC,id DESC LIMIT 1",
                (rs,n) -> new String[]{rs.getString(1),rs.getString(2),rs.getString(3)}, jobId, index);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No recommendation exists");
        if (!DisputeFingerprint.of(dispute).equals(rows.get(0)[1]) || !isCurrent(dispute, rows.get(0)[2])) throw new ResponseStatusException(HttpStatus.CONFLICT, "Recommendation is stale; analyze the current evidence");
        try { return gson.fromJson(rows.get(0)[0], ArbitrationRecommendation.class); }
        catch (RuntimeException e) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Stored recommendation is invalid"); }
    }
    String contextFingerprint(OnChainJobReader.Dispute dispute) {
        var context = buildContext(dispute, requireMetadata(dispute.jobId(), dispute.index()), new ArrayList<>(), new HashSet<>());
        return sha256(context.toString().getBytes(StandardCharsets.UTF_8));
    }
    boolean isCurrent(OnChainJobReader.Dispute dispute, String expectedContextHash) {
        return contextFingerprint(dispute).equals(expectedContextHash);
    }
    private String[] requireMetadata(long jobId, int index) {
        var rows = jdbc.query("SELECT j.title,j.description,m.title,m.acceptance_criteria FROM job_metadata j JOIN milestone_metadata m ON m.job_id=j.on_chain_job_id WHERE j.on_chain_job_id=? AND m.milestone_index=?",
                (rs,n) -> new String[]{rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4)}, jobId, index);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Milestone metadata not found");
        return rows.get(0);
    }
    private JsonObject buildContext(OnChainJobReader.Dispute dispute, String[] metadata, List<String> flags, Set<String> visibleHashes) {
        JsonObject context = new JsonObject();
        JsonObject terms = new JsonObject(); terms.addProperty("title", metadata[0]); terms.addProperty("description", metadata[1]); context.add("jobTerms", terms);
        JsonObject milestone = new JsonObject(); milestone.addProperty("index", dispute.index()); milestone.addProperty("title", metadata[2]);
        milestone.addProperty("acceptanceCriteria", metadata[3]); milestone.addProperty("amount", dispute.amount()); context.add("milestone", milestone);
        String clientStatement = statement(dispute.jobId(), dispute.index(), dispute.job().client());
        String workerStatement = statement(dispute.jobId(), dispute.index(), dispute.job().freelancer());
        if (clientStatement == null) flags.add("Client statement missing");
        if (workerStatement == null) flags.add("Freelancer statement missing");
        JsonObject clientCase = caseObject(clientStatement); JsonObject workerCase = caseObject(workerStatement);
        JsonArray submissionItems = new JsonArray(); JsonObject submission = new JsonObject(); submission.add("evidenceItems", submissionItems);
        context.add("submission", submission); context.add("clientCase", clientCase); context.add("freelancerCase", workerCase);
        Set<String> chainHashes = new HashSet<>(dispute.clientEvidence()); chainHashes.addAll(dispute.freelancerEvidence()); chainHashes.add(dispute.submissionHash());
        Set<String> seen = new HashSet<>();
        if (!chainHashes.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(chainHashes.size(), "?"));
            List<Object> args = new ArrayList<>(); args.add(dispute.jobId()); args.add(dispute.index());
            args.add(dispute.job().client()); args.add(dispute.job().freelancer()); args.addAll(chainHashes);
            String sql = "SELECT DISTINCT ON (sha256,uploaded_by) id,uploaded_by,sha256,content_type,CASE WHEN content_type='text/plain' AND octet_length(content)<=16384 THEN content ELSE NULL END FROM evidence_items WHERE job_id=? AND milestone_index=? AND uploaded_by IN (?,?) AND sha256 IN (" + placeholders + ") ORDER BY sha256,uploaded_by,created_at DESC,id DESC";
            jdbc.query(sql, rs -> {
                String owner = rs.getString(2), hash = rs.getString(3), type = rs.getString(4);
                boolean isClient = owner.equals(dispute.job().client()) && dispute.clientEvidence().contains(hash);
                boolean isWorker = owner.equals(dispute.job().freelancer()) && (dispute.freelancerEvidence().contains(hash) || dispute.submissionHash().equals(hash));
                if (!isClient && !isWorker) return;
                seen.add(hash);
                byte[] bytes = rs.getBytes(5);
                if (bytes == null) { flags.add("Evidence " + hash + " is " + type + " or too large for text analysis"); return; }
                if (!sha256(bytes).equals(hash)) { flags.add("Evidence hash mismatch: " + hash); return; }
                String text = new String(bytes, StandardCharsets.UTF_8);
                if (text.length() > MAX_FILE_CHARS) { text = text.substring(0, MAX_FILE_CHARS); flags.add("Evidence " + hash + " was truncated"); }
                JsonObject item = new JsonObject(); item.addProperty("name", rs.getObject(1).toString()); item.addProperty("text", text); item.addProperty("sha256", hash);
                if (isClient) clientCase.getAsJsonArray("evidenceItems").add(item);
                if (isWorker) {
                    workerCase.getAsJsonArray("evidenceItems").add(item);
                    if (hash.equals(dispute.submissionHash())) submissionItems.add(item.deepCopy());
                }
                visibleHashes.add(hash);
            }, args.toArray());
        }
        for (String hash : chainHashes) if (!seen.contains(hash)) flags.add("On-chain evidence not available: " + hash);
        JsonArray timeline = new JsonArray();
        timeline.add(event(dispute.submittedAt(), "milestone submitted")); timeline.add(event(dispute.raisedAt(), "dispute raised")); context.add("timeline", timeline);
        return context;
    }
    private String statement(long job, int index, String address) {
        var rows = jdbc.query("SELECT statement FROM dispute_statements WHERE job_id=? AND milestone_index=? AND author_address=? ORDER BY id DESC LIMIT 1", (rs,n) -> rs.getString(1), job, index, address);
        return rows.isEmpty() ? null : rows.get(0);
    }
    private static JsonObject caseObject(String statement) {
        JsonObject result = new JsonObject(); if (statement != null) result.addProperty("statement", statement); else result.add("statement", com.google.gson.JsonNull.INSTANCE);
        result.add("evidenceItems", new JsonArray()); return result;
    }
    private static JsonObject event(long timestamp, String event) { JsonObject result = new JsonObject(); result.addProperty("at", Instant.ofEpochSecond(timestamp).toString()); result.addProperty("event", event); return result; }
    private static void requireArbiter(OnChainJobReader.Dispute dispute, String actor, boolean arbiterScope) {
        if (!arbiterScope || actor.equals(dispute.job().client()) || actor.equals(dispute.job().freelancer())) throw forbidden();
    }
    private static ResponseStatusException forbidden() { return new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorized for this dispute"); }
    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
