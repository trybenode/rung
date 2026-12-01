
package com.trybenode.rung.service;

import org.stellar.sdk.KeyPair;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class WalletAuthService {

    private final JdbcTemplate jdbc;
    private final JwtEncoder encoder;
    private final String issuer;
    private final String audience;
    private final String domain;
    private final String network;
    private final Set<String> admins;
    private final Set<String> arbiters;
    private final Set<String> identityReviewers;

    private final SecureRandom random = new SecureRandom();

    public WalletAuthService(
            JdbcTemplate jdbc,
            JwtEncoder encoder,
            @Value("${rung.auth.issuer}") String issuer,
            @Value("${rung.auth.audience}") String audience,
            @Value("${rung.auth.domain}") String domain,
            @Value("${rung.auth.network}") String network,
            @Value("${rung.auth.admin-addresses:}") String admins,
            @Value("${rung.auth.arbiter-addresses:}") String arbiters,
            @Value("${rung.auth.identity-reviewer-addresses:}") String identityReviewers) {

        this.jdbc = jdbc;
        this.encoder = encoder;
        this.issuer = issuer;
        this.audience = audience;
        this.domain = domain;
        this.network = network;
        this.admins = addresses(admins);
        this.arbiters = addresses(arbiters);
        this.identityReviewers = addresses(identityReviewers);
    }

    public record ChallengeResponse(
            UUID challengeId,
            String message,
            Instant expiresAt
    ) {}

    public record TokenResponse(
            String accessToken,
            String tokenType,
            long expiresIn
    ) {}

    public ChallengeResponse createChallenge(String address) {
        validateAddress(address);

        byte[] nonceBytes = new byte[32];
        random.nextBytes(nonceBytes);

        String nonce = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(nonceBytes);

        UUID id = UUID.randomUUID();
        var databaseExpiry = jdbc.queryForObject("SELECT now() + interval '5 minutes'", java.time.OffsetDateTime.class);
        if (databaseExpiry == null) throw new IllegalStateException("Database clock unavailable");
        Instant expiry = databaseExpiry.toInstant();

        String message = """
                Rung wallet authentication
                Domain: %s
                Network: %s
                Address: %s
                Challenge ID: %s
                Nonce: %s
                Expires At: %s

                Sign this message to log in to Rung.
                This does not authorize a payment.
                """.formatted(
                    domain, network, address,
                    id, nonce, expiry
                );

        jdbc.update("""
            INSERT INTO auth_challenges
                (id, address, message_hash, expire_at)
            VALUES (?, ?, ?, ?)
            """,
            id, address, sha256(message), databaseExpiry
        );

        return new ChallengeResponse(id, message, expiry);
    }

    public TokenResponse verifyAndIssue(
            UUID challengeId,
            String address,
            String message,
            String signatureBase64) {

        validateAddress(address);

        if (message == null || message.length() > 2048
                || signatureBase64 == null
                || signatureBase64.length() > 256) {
            throw unauthorized();
        }

        byte[] signature;
        try {
            signature = Base64.getDecoder()
                    .decode(signatureBase64);
        } catch (IllegalArgumentException ex) {
            throw unauthorized();
        }

        if (signature.length != 64) {
            throw unauthorized();
        }

        boolean valid;
        try {
            valid = KeyPair.fromAccountId(address)
                    .verifyMessage(message, signature);
        } catch (RuntimeException ex) {
            throw unauthorized();
        }

        if (!valid) {
            throw unauthorized();
        }

        // This UPDATE is atomic. Only one concurrent
        // request can successfully redeem the challenge.
        int updated = jdbc.update("""
            UPDATE auth_challenges
            SET consumed_at = NOW()
            WHERE id = ?
              AND address = ?
              AND message_hash = ?
              AND consumed_at IS NULL
              AND expire_at > NOW()
            """,
            challengeId, address, sha256(message)
        );

        if (updated != 1) {
            throw unauthorized();
        }

        Instant now = Instant.now();
        Instant expiry = now.plus(Duration.ofMinutes(15));

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(java.util.List.of(audience))
                .subject(address)
                .issuedAt(now)
                .expiresAt(expiry)
                .id(UUID.randomUUID().toString())
                .claim("scope", "rung.user" + (admins.contains(address) ? " rung.admin" : "")
                        + (arbiters.contains(address) ? " rung.arbiter" : "")
                        + (identityReviewers.contains(address) ? " rung.identity_review" : ""))
                .build();

        JwsHeader header = JwsHeader
                .with(MacAlgorithm.HS256)
                .build();

        String token = encoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();

        return new TokenResponse(token, "Bearer", 900);
    }

    private static Set<String> addresses(String value) {
        return Stream.of(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    private void validateAddress(String address) {
        try {
            if (address == null
                    || !address.startsWith("G")
                    || !KeyPair.fromAccountId(address)
                            .getAccountId().equals(address)) {
                throw unauthorized();
            }
        } catch (IllegalArgumentException ex) {
            throw unauthorized();
        }
    }

    private String sha256(String input) {
        try {
            byte[] digest = MessageDigest
                .getInstance("SHA-256")
                .digest(input.getBytes(
                    StandardCharsets.UTF_8
                ));

            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private ResponseStatusException unauthorized() {
        return new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Invalid, expired, or already-used challenge"
        );
    }
}
