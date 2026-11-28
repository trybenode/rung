package com.trybenode.rung.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.stellar.sdk.KeyPair;
import org.stellar.sdk.StrKey;

@Service
public class WalletAuthService {
    private final JdbcTemplate jdbc;
    private final JwtEncoder encoder;
    private final String issuer, audience, domain, network;
    private final Set<String> admins, arbiters;
    private final SecureRandom random = new SecureRandom();

    public WalletAuthService(JdbcTemplate jdbc, JwtEncoder encoder,
            @Value("${rung.auth.issuer}") String issuer, @Value("${rung.auth.audience}") String audience,
            @Value("${rung.auth.domain}") String domain, @Value("${rung.auth.network}") String network,
            @Value("${rung.auth.admin-addresses:}") String admins,
            @Value("${rung.auth.arbiter-addresses:}") String arbiters) {
        this.jdbc = jdbc; this.encoder = encoder; this.issuer = issuer; this.audience = audience;
        this.domain = domain; this.network = network; this.admins = addresses(admins); this.arbiters = addresses(arbiters);
    }
    private static Set<String> addresses(String raw) {
        return Stream.of(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }
    public record ChallengeResponse(UUID challengeId, String message, Instant expiresAt) {}
    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {}

    public ChallengeResponse createChallenge(String address) {
        validateAddress(address);
        byte[] nonce = new byte[32]; random.nextBytes(nonce);
        UUID id = UUID.randomUUID();
        // The database clock controls expiry and the returned value.
        Instant expires = jdbc.queryForObject("SELECT now() + interval '5 minutes'", java.time.OffsetDateTime.class).toInstant();
        String message = "Rung wallet login\nDomain: " + domain + "\nNetwork: " + network + "\nAddress: " + address
                + "\nChallenge: " + id + "\nNonce: " + Base64.getUrlEncoder().withoutPadding().encodeToString(nonce)
                + "\nExpires: " + expires;
        jdbc.update("INSERT INTO auth_challenges (id,address,message_hash,expire_at) VALUES (?,?,?,?)",
                id, address, hash(message), java.time.OffsetDateTime.ofInstant(expires, java.time.ZoneOffset.UTC));
        return new ChallengeResponse(id, message, expires);
    }

    public TokenResponse verifyAndIssue(UUID id, String address, String message, String signature) {
        validateAddress(address);
        try {
            byte[] bytes = Base64.getDecoder().decode(signature);
            if (bytes.length != 64 || !KeyPair.fromAccountId(address).verifyMessage(message, bytes)) throw denied();
        } catch (IllegalArgumentException e) { throw denied(); }
        // Atomic conditional update prevents replay, including two concurrent valid requests.
        int consumed = jdbc.update("UPDATE auth_challenges SET consumed_at = now() WHERE id = ? AND address = ? AND message_hash = ? AND consumed_at IS NULL AND expire_at > now()",
                id, address, hash(message));
        if (consumed != 1) throw denied();
        Instant now = Instant.now();
        String scope = "rung.user" + (admins.contains(address) ? " rung.admin" : "") + (arbiters.contains(address) ? " rung.arbiter" : "");
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).audience(java.util.List.of(audience)).subject(address)
                .issuedAt(now).expiresAt(now.plusSeconds(3600)).claim("scope", scope).build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new TokenResponse(token, "Bearer", 3600);
    }
    private static void validateAddress(String address) {
        if (address == null || !StrKey.isValidEd25519PublicKey(address))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Stellar address");
    }
    private static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired authentication challenge"); }
    private static String hash(String message) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(message.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
