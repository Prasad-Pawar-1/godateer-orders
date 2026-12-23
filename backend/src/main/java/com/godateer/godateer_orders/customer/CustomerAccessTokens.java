package com.godateer.godateer_orders.customer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

@Component
class CustomerAccessTokens {
    private static final Duration LIFETIME = Duration.ofMinutes(15);
    private final JwtEncoder encoder;
    private final String issuer;
    private final String audience;

    CustomerAccessTokens(JwtEncoder encoder, @Value("${app.auth.jwt.issuer}") String issuer,
            @Value("${app.auth.jwt.audience}") String audience) {
        this.encoder = encoder;
        this.issuer = issuer;
        this.audience = audience;
    }

    String issue(AuthenticatedAccount account) {
        Instant issuedAt = Instant.now();
        var claims = JwtClaimsSet.builder()
                .subject(Long.toString(account.id()))
                .id(UUID.randomUUID().toString())
                .claim("auth_version", account.authVersion())
                .issuer(issuer)
                .audience(List.of(audience))
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(LIFETIME))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
