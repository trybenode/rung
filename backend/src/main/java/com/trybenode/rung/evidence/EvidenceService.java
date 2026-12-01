package com.trybenode.rung.evidence;

import com.trybenode.rung.stellar.OnChainJobReader;
import com.trybenode.rung.dispute.DisputeSealService;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EvidenceService {
    private static final int MAX_BYTES = 1024 * 1024;
    public record Evidence(UUID id, String sha256Hex, String contentType, String uploadedBy, OffsetDateTime createdAt) {}
    public record Download(String contentType, byte[] content) {}
    private final JdbcTemplate jdbc;
    private final OnChainJobReader chain;
    private final DisputeSealService seals;
    public EvidenceService(JdbcTemplate jdbc, OnChainJobReader chain, DisputeSealService seals) { this.jdbc = jdbc; this.chain = chain; this.seals = seals; }

    @Transactional
    public Evidence upload(long jobId, int index, String actor, MultipartFile file, String expectedHash) {
        authorize(jobId, index, actor, false, true);
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) throw bad("File must be between 1 byte and 1 MiB");
        byte[] content;
        try { content = file.getBytes(); } catch (IOException e) { throw bad("Unable to read file"); }
        if (content.length == 0 || content.length > MAX_BYTES) throw bad("Invalid file size");
        String type = contentType(content);
        String hash = hash(content);
        if (expectedHash != null && (!expectedHash.matches("[0-9a-f]{64}") || !MessageDigest.isEqual(hash.getBytes(StandardCharsets.US_ASCII), expectedHash.getBytes(StandardCharsets.US_ASCII))))
            throw bad("Evidence hash does not match file");
        Boolean exists = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM milestone_metadata WHERE job_id = ? AND milestone_index = ?)", Boolean.class, jobId, index);
        if (!Boolean.TRUE.equals(exists)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Milestone metadata not found");
        seals.lockOpen(jobId,index);
        UUID id = UUID.randomUUID();
        OffsetDateTime created = jdbc.queryForObject("INSERT INTO evidence_items (id,job_id,milestone_index,uploaded_by,sha256,content_type,content) VALUES (?,?,?,?,?,?,?) RETURNING created_at", OffsetDateTime.class, id, jobId, index, actor, hash, type, content);
        return new Evidence(id, hash, type, actor, created);
    }
    @Transactional(readOnly = true)
    public List<Evidence> list(long jobId, int index, String actor, boolean arbiterScope) {
        authorize(jobId, index, actor, arbiterScope, false);
        return jdbc.query("SELECT id,sha256,content_type,uploaded_by,created_at FROM evidence_items WHERE job_id=? AND milestone_index=? ORDER BY created_at,id",
                (rs,n) -> new Evidence(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getObject(5, OffsetDateTime.class)), jobId, index);
    }
    @Transactional(readOnly = true)
    public Download download(long jobId, int index, UUID id, String actor, boolean arbiterScope) {
        authorize(jobId, index, actor, arbiterScope, false);
        var found = jdbc.query("SELECT content_type,content FROM evidence_items WHERE job_id=? AND milestone_index=? AND id=?",
                (rs,n) -> new Download(rs.getString(1), rs.getBytes(2)), jobId, index, id);
        if (found.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found");
        return found.get(0);
    }
    private void authorize(long jobId, int index, String actor, boolean arbiterScope, boolean upload) {
        var job = chain.getJob(jobId);
        if (index < 0 || index >= job.milestoneCount()) throw bad("Invalid milestone index");
        if (actor.equals(job.client()) || actor.equals(job.freelancer())) return;
        if (!upload && arbiterScope) return;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorized for this evidence");
    }
    private static String contentType(byte[] content) {
        if (content.length >= 5 && content[0]=='%' && content[1]=='P' && content[2]=='D' && content[3]=='F' && content[4]=='-') return "application/pdf";
        try {
            var text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content));
            while (text.hasRemaining()) {
                char c = text.get();
                if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t') throw bad("Only UTF-8 text and PDF files are permitted");
            }
            return "text/plain";
        } catch (CharacterCodingException e) { throw bad("Only UTF-8 text and PDF files are permitted"); }
    }
    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
