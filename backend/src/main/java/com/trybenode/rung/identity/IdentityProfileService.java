package com.trybenode.rung.identity;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IdentityProfileService {
    private final JdbcTemplate jdbc;
    private final IdentityCrypto crypto;
    private final IdentityGate gate;
    public IdentityProfileService(JdbcTemplate jdbc,IdentityCrypto crypto,IdentityGate gate) { this.jdbc=jdbc; this.crypto=crypto; this.gate=gate; }
    @Transactional
    public void save(String wallet,String name,String dateOfBirth) {
        gate.requireEnabled();
        if (name==null || name.isBlank() || name.length()>200) throw bad();
        try { if (!LocalDate.parse(dateOfBirth).isBefore(LocalDate.now())) throw bad(); }
        catch (java.time.format.DateTimeParseException | NullPointerException e) { throw bad(); }
        JsonObject profile=new JsonObject(); profile.addProperty("fullName",name); profile.addProperty("dateOfBirth",dateOfBirth);
        byte[] encrypted=crypto.encrypt(profile.toString().getBytes(StandardCharsets.UTF_8),"profile:"+wallet);
        jdbc.update("INSERT INTO identity_profiles (wallet,encrypted_profile) VALUES (?,?) ON CONFLICT DO NOTHING",wallet,encrypted);
        jdbc.queryForObject("SELECT wallet FROM identity_profiles WHERE wallet=? FOR UPDATE",String.class,wallet);
        Boolean pending=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM identity_cases WHERE wallet=? AND status IN ('PENDING','PROCESSING','READY'))",Boolean.class,wallet);
        if (Boolean.TRUE.equals(pending)) throw new ResponseStatusException(HttpStatus.CONFLICT,"Complete the pending identity review first");
        jdbc.update("UPDATE identity_review_periods SET valid_to=now() WHERE wallet=? AND valid_to IS NULL",wallet);
        jdbc.update("UPDATE identity_profiles SET encrypted_profile=?,document_reviewed=false,document_fingerprint=NULL,reviewed_at=NULL,updated_at=now() WHERE wallet=?",encrypted,wallet);
        jdbc.update("INSERT INTO identity_audit (actor,event) VALUES (?,'PROFILE_UPDATED')",wallet);
    }
    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid identity profile"); }
}
