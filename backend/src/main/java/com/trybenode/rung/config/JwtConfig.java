package com.trybenode.rung.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;

import java.util.Base64;

@Configuration
public class JwtConfig {

    @Bean
    SecretKey jwtSigningKey(
            @Value("${rung.auth.jwt-secret}") String secret) {
        byte[] bytes = Base64.getDecoder().decode(secret);

        if (bytes.length < 32) {
            throw new IllegalStateException(
                    "JWT signing key must be at least 256 bits");
        }

        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(
                new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(
            SecretKey key,
            @Value("${rung.auth.issuer}") String issuer,
            @Value("${rung.auth.audience}") String audience) {

        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();

        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<java.util.List<String>>(
                        "aud",
                        audiences -> audiences != null
                                && audiences.contains(audience)),
                jwt -> jwt.getExpiresAt() != null && jwt.getSubject() != null
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Missing required claims", null)));

        decoder.setJwtValidator(validator);
        return decoder;
    }
}
