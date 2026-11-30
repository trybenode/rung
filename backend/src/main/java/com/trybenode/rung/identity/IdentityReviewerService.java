package com.trybenode.rung.identity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Human decisions are recorded separately from the advisory local comparison. */
@Service
public class IdentityReviewerService {
    public record QueueItem(UUID id,String wallet,String status) {}
    public record Detail(UUID id,String wallet,String country,String type,Object profile,Object comparison,String assurance) {}
    public record Document(byte[] bytes,String contentType) {}
    private record Case(UUID id,String wallet,String status,String country,String type,String contentType,String fingerprint,byte[] document,String comparison,boolean hold) {}
    private final JdbcTemplate jdbc;
    private final IdentityCrypto crypto;
    private final IdentityGate gate;
    public IdentityReviewerService(JdbcTemplate jdbc,IdentityCrypto crypto,IdentityGate gate) { this.jdbc=jdbc; this.crypto=crypto; this.gate=gate; }
    public List<QueueItem> queue(String actor) {
        gate.requireEnabled();
        return jdbc.query("SELECT id,wallet,status FROM identity_cases WHERE status='READY' AND wallet<>? ORDER BY created_at LIMIT 50",(rs,n)->new QueueItem(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3)),actor);
    }
    @Transactional
    public Detail detail(UUID id,String actor) {
        gate.requireEnabled(); Case c=locked(id,actor);
        byte[] profile=jdbc.queryForObject("SELECT encrypted_profile FROM identity_profiles WHERE wallet=?",byte[].class,c.wallet());
        if (profile==null || c.comparison()==null) throw unavailable();
        Object parsedProfile=new com.google.gson.Gson().fromJson(new String(crypto.decrypt(profile,"profile:"+c.wallet()),StandardCharsets.UTF_8),java.util.Map.class);
        Object comparison=new com.google.gson.Gson().fromJson(c.comparison(),java.util.Map.class);
        audit(id,actor,"DETAIL_VIEWED");
        return new Detail(id,c.wallet(),c.country(),c.type(),parsedProfile,comparison,"document_match_only");
    }
    @Transactional
    public Document document(UUID id,String actor) {
        gate.requireEnabled(); Case c=locked(id,actor);
        if (c.document()==null) throw unavailable();
        byte[] bytes=crypto.decrypt(c.document(),"identity-document:"+id);
        audit(id,actor,"DOCUMENT_VIEWED"); return new Document(bytes,c.contentType());
    }
    @Transactional
    public void decide(UUID id,String actor,boolean approve,String code) {
        gate.requireEnabled(); Case c=locked(id,actor);
        if (!"READY".equals(c.status())) throw unavailable();
        Set<String> allowed=approve?Set.of("MATCHED","MISMATCH_OVERRIDE"):Set.of("MISMATCH","UNREADABLE","FRAUD_SUSPECTED");
        if (!allowed.contains(code)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid decision code");
        if (approve && "MATCHED".equals(code)) {
            var comparison=JsonParser.parseString(c.comparison()).getAsJsonObject();
            if (!comparison.get("nameMatch").getAsBoolean() || !comparison.get("dateOfBirthMatch").getAsBoolean() || !comparison.get("documentNumberMatch").getAsBoolean())
                throw new ResponseStatusException(HttpStatus.CONFLICT,"Comparison requires an explicit mismatch override");
        }
        jdbc.queryForObject("SELECT wallet FROM identity_profiles WHERE wallet=? FOR UPDATE",String.class,c.wallet());
        jdbc.update("UPDATE identity_review_periods SET valid_to=now() WHERE wallet=? AND valid_to IS NULL",c.wallet());
        if (approve) jdbc.update("INSERT INTO identity_review_periods(wallet,document_fingerprint,valid_from) VALUES (?,?,now())",c.wallet(),c.fingerprint());
        jdbc.update("UPDATE identity_profiles SET document_reviewed=?,document_fingerprint=?,reviewed_at=now(),updated_at=now() WHERE wallet=?",approve,approve?c.fingerprint():null,c.wallet());
        jdbc.update("UPDATE identity_cases SET status=?,reviewer=?,decision_code=?,reviewed_at=now() WHERE id=?",approve?"APPROVED":"REJECTED",actor,code,id);
        if (!c.hold()) eraseDocument(id);
        audit(id,actor,approve?"REVIEW_APPROVED":"REVIEW_REJECTED");
    }
    @Transactional
    public void hold(UUID id,String actor,boolean hold,String reason) {
        gate.requireEnabled(); Case c=locked(id,actor);
        if (hold && c.document()==null) throw unavailable();
        if (hold && (reason==null || !Set.of("LEGAL_OBLIGATION","LITIGATION","FRAUD_INVESTIGATION").contains(reason)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A valid hold reason is required");
        jdbc.update("UPDATE identity_cases SET legal_hold=?,legal_hold_reason=? WHERE id=?",hold,hold?reason:null,id);
        if (!hold && ("APPROVED".equals(c.status()) || "REJECTED".equals(c.status()) || "REVOKED".equals(c.status()))) eraseDocument(id);
        jdbc.update("INSERT INTO identity_audit(case_id,actor,event,reason) VALUES (?,?,?,?)",id,actor,hold?"HOLD_PLACED":"HOLD_RELEASED",hold?reason:null);
    }
    @Transactional
    public void eraseSubject(String wallet) {
        gate.requireEnabled();
        var profiles=jdbc.query("SELECT wallet FROM identity_profiles WHERE wallet=? FOR UPDATE",(rs,n)->rs.getString(1),wallet);
        if (profiles.isEmpty()) return;
        Boolean held=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM identity_cases WHERE wallet=? AND legal_hold)",Boolean.class,wallet);
        if (Boolean.TRUE.equals(held)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Identity data is under legal hold");
        var ids=jdbc.query("SELECT id FROM identity_cases WHERE wallet=? FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),wallet);
        for (UUID id:ids) { eraseDocument(id); jdbc.update("UPDATE identity_cases SET status='REVOKED',document_fingerprint=NULL,comparison_json=NULL,lease_id=NULL,lease_until=NULL WHERE id=?",id); }
        jdbc.update("DELETE FROM identity_review_periods WHERE wallet=?",wallet);
        jdbc.update("UPDATE identity_profiles SET encrypted_profile=NULL,document_reviewed=false,document_fingerprint=NULL,reviewed_at=NULL,updated_at=now() WHERE wallet=?",wallet);
        jdbc.update("INSERT INTO identity_audit(actor,event) VALUES (?,'SUBJECT_ERASURE')",wallet);
    }
    private Case locked(UUID id,String actor) {
        var owners=jdbc.query("SELECT wallet FROM identity_cases WHERE id=?",(rs,n)->rs.getString(1),id);
        if (owners.isEmpty() || owners.get(0).equals(actor)) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Identity case not found");
        jdbc.queryForObject("SELECT wallet FROM identity_profiles WHERE wallet=? FOR UPDATE",String.class,owners.get(0));
        var rows=jdbc.query("SELECT id,wallet,status,issuing_country,document_type,content_type,document_fingerprint,encrypted_document,comparison_json,legal_hold FROM identity_cases WHERE id=? FOR UPDATE",(rs,n)->new Case(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7),rs.getBytes(8),rs.getString(9),rs.getBoolean(10)),id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Identity case not found");
        return rows.get(0);
    }
    private void eraseDocument(UUID id) {
        jdbc.update("UPDATE identity_cases SET encrypted_document=NULL,encrypted_number=NULL,document_deleted_at=COALESCE(document_deleted_at,now()) WHERE id=?",id);
        jdbc.update("INSERT INTO identity_erasure_requests(case_id) VALUES (?) ON CONFLICT(case_id) DO NOTHING",id);
    }
    private void audit(UUID id,String actor,String event) { jdbc.update("INSERT INTO identity_audit(case_id,actor,event) VALUES (?,?,?)",id,actor,event); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.CONFLICT,"Identity case is unavailable"); }
}
