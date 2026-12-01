package com.trybenode.rung.agent;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** A dedicated asymmetric key prevents the Python process from minting backend authority. */
@Service
public class AgentTokenService {
    private final String privateKeyBase64;
    public AgentTokenService(@Value("${rung.agent.private-key-b64:}") String privateKeyBase64) { this.privateKeyBase64=privateKeyBase64; }
    private RSAPrivateCrtKey key() throws Exception {
        var key=(RSAPrivateCrtKey)KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKeyBase64)));
        if (key.getModulus().bitLength()<2048) throw new IllegalArgumentException("Weak key");
        return key;
    }
    public String issue(UUID runId, String manifestHash) { return issue(runId,manifestHash,"rung-agent"); }
    public String issueIdentity(UUID runId, String contextHash) { return issue(runId,contextHash,"rung-identity"); }
    private String issue(UUID runId, String manifestHash, String audience) {
        try {
            var now=Instant.now(); var claims=new JWTClaimsSet.Builder().issuer("rung-backend").audience(audience)
                    .subject(runId.toString()).jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plusSeconds(60))).claim("ctx",manifestHash).build();
            var token=new SignedJWT(new JWSHeader(JWSAlgorithm.RS256),claims);
            token.sign(new RSASSASigner(key())); return token.serialize();
        } catch (Exception e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Agent signing key is unavailable"); }
    }
    public String verify(String bearer, UUID runId) {
        try {
            if (bearer==null || !bearer.startsWith("Bearer ")) throw new IllegalArgumentException();
            var token=SignedJWT.parse(bearer.substring(7)); var privateKey=key();
            var publicKey=KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(privateKey.getModulus(),privateKey.getPublicExponent()));
            if (!JWSAlgorithm.RS256.equals(token.getHeader().getAlgorithm()) || !token.verify(new RSASSAVerifier((java.security.interfaces.RSAPublicKey)publicKey))) throw new IllegalArgumentException();
            var c=token.getJWTClaimsSet(); var now=Instant.now();
            if (!"rung-backend".equals(c.getIssuer()) || !c.getAudience().contains("rung-agent") || !runId.toString().equals(c.getSubject())
                    || c.getExpirationTime()==null || !c.getExpirationTime().toInstant().isAfter(now)
                    || c.getIssueTime()==null || c.getIssueTime().toInstant().isAfter(now.plusSeconds(5))
                    || c.getExpirationTime().toInstant().isAfter(c.getIssueTime().toInstant().plusSeconds(90)) || c.getJWTID()==null) throw new IllegalArgumentException();
            String hash=c.getStringClaim("ctx"); if (hash==null || !hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException();
            return hash;
        } catch (Exception e) { throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid agent credential"); }
    }
    public static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
}
