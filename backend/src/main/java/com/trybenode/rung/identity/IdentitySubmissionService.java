package com.trybenode.rung.identity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IdentitySubmissionService {
    private final IdentityGate gate;
    private final IdentityCrypto crypto;
    private final IdentityCaseStore store;
    public IdentitySubmissionService(IdentityGate gate,IdentityCrypto crypto,IdentityCaseStore store) { this.gate=gate; this.crypto=crypto; this.store=store; }
    public UUID submit(String wallet,String country,String type,String number,MultipartFile file) {
        gate.requireEnabled();
        if (country==null || !country.matches("[A-Za-z]{2}") || type==null || !java.util.List.of("passport","national_id").contains(type)
                || number==null || !number.matches("[A-Za-z0-9 -]{4,80}") || file==null || file.isEmpty() || file.getSize()>1024*1024) throw bad();
        byte[] bytes; try { bytes=file.getBytes(); } catch (IOException e) { throw bad(); }
        if (bytes.length==0 || bytes.length>1024*1024) throw bad();
        String contentType=contentType(bytes); String code=country.toUpperCase(Locale.ROOT); UUID id=UUID.randomUUID();
        String fingerprint=crypto.fingerprint(code,type,number);
        byte[] encryptedNumber=crypto.encrypt(number.getBytes(StandardCharsets.UTF_8),"identity-number:"+id);
        byte[] encryptedDocument=crypto.encrypt(bytes,"identity-document:"+id);
        return store.create(wallet,type,code,contentType,fingerprint,encryptedNumber,encryptedDocument,id);
    }
    private static String contentType(byte[] bytes) {
        if (bytes.length>=5 && bytes[0]=='%' && bytes[1]=='P' && bytes[2]=='D' && bytes[3]=='F' && bytes[4]=='-') return "application/pdf";
        if (bytes.length>=8 && java.util.Arrays.equals(java.util.Arrays.copyOf(bytes,8),new byte[]{(byte)0x89,80,78,71,13,10,26,10})) return "image/png";
        if (bytes.length>=3 && (bytes[0]&255)==255 && (bytes[1]&255)==216 && (bytes[2]&255)==255) return "image/jpeg";
        throw bad();
    }
    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid identity document"); }
}
