package com.trybenode.rung.identity;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Owns identity-case transactions and fences late OCR responses with a lease UUID. */
@Service
public class IdentityCaseStore {
    public record Claimed(UUID id,String wallet,String contentType,byte[] document,byte[] number,byte[] profile,UUID lease) {}
    public record Status(UUID id,String status,boolean documentReviewed,String assurance,OffsetDateTime createdAt) {}
    private final JdbcTemplate jdbc;
    public IdentityCaseStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    @Transactional
    public UUID create(String wallet,String type,String country,String contentType,String fingerprint,byte[] number,byte[] document,UUID id) {
        var profile=jdbc.query("SELECT wallet FROM identity_profiles WHERE wallet=? AND encrypted_profile IS NOT NULL FOR UPDATE",(rs,n)->rs.getString(1),wallet);
        if (profile.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Identity profile is required");
        try {
            jdbc.update("INSERT INTO identity_cases (id,wallet,status,content_type,issuing_country,document_type,document_fingerprint,encrypted_number,encrypted_document) VALUES (?,?,'PENDING',?,?,?,?,?,?)",id,wallet,contentType,country,type,fingerprint,number,document);
        } catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"An identity review is already open"); }
        event(id,wallet,"DOCUMENT_SUBMITTED"); return id;
    }
    @Transactional
    public Claimed claim(UUID id,String wallet) {
        UUID lease=UUID.randomUUID();
        var rows=jdbc.query("UPDATE identity_cases SET status='PROCESSING',lease_id=?,lease_until=now()+interval '60 seconds' WHERE id=? AND wallet=? AND (status='PENDING' OR (status='PROCESSING' AND lease_until<now())) RETURNING id,wallet,content_type,encrypted_document,encrypted_number",(rs,n)->new Object[]{rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getBytes(4),rs.getBytes(5)},lease,id,wallet);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Identity review is unavailable or already processing");
        var profile=jdbc.query("SELECT encrypted_profile FROM identity_profiles WHERE wallet=?",(rs,n)->rs.getBytes(1),wallet);
        if (profile.isEmpty() || profile.get(0)==null) throw new ResponseStatusException(HttpStatus.CONFLICT,"Identity profile is unavailable");
        Object[] row=rows.get(0); event(id,wallet,"COMPARISON_STARTED");
        return new Claimed(id,wallet,(String)row[2],(byte[])row[3],(byte[])row[4],profile.get(0),lease);
    }
    @Transactional
    public void complete(Claimed claim,String comparison) {
        int changed=jdbc.update("UPDATE identity_cases SET status='READY',comparison_json=?,lease_id=NULL,lease_until=NULL WHERE id=? AND wallet=? AND status='PROCESSING' AND lease_id=? AND lease_until>now()",comparison,claim.id(),claim.wallet(),claim.lease());
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"Identity comparison expired or was cancelled");
        event(claim.id(),claim.wallet(),"COMPARISON_READY");
    }
    @Transactional
    public void fail(Claimed claim) {
        int changed=jdbc.update("UPDATE identity_cases SET status='PENDING',lease_id=NULL,lease_until=NULL WHERE id=? AND wallet=? AND status='PROCESSING' AND lease_id=?",claim.id(),claim.wallet(),claim.lease());
        if (changed==1) event(claim.id(),claim.wallet(),"COMPARISON_FAILED");
    }
    public Status status(String wallet) {
        List<Status> rows=jdbc.query("SELECT c.id,c.status,p.document_reviewed,c.created_at FROM identity_cases c JOIN identity_profiles p ON p.wallet=c.wallet WHERE c.wallet=? ORDER BY c.created_at DESC,c.id DESC LIMIT 1",(rs,n)->new Status(rs.getObject(1,UUID.class),rs.getString(2),rs.getBoolean(3),"document_match_only",rs.getObject(4,OffsetDateTime.class)),wallet);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Identity review not found"); return rows.get(0);
    }
    void event(UUID id,String actor,String type) { jdbc.update("INSERT INTO identity_audit (case_id,actor,event) VALUES (?,?,?)",id,actor,type); }
}
