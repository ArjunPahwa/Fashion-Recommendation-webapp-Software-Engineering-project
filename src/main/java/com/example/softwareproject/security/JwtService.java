package com.example.softwareproject.security;

import com.example.softwareproject.customer.CustomerRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and verifies the bearer tokens used for authentication.
 *
 * The signing key is supplied by configuration and has no default, so a
 * missing key is a startup failure rather than a weak secret. HS256 requires
 * at least 256 bits of key material; a shorter secret is rejected here rather
 * than at the first login attempt.
 */
@Service
public class JwtService {

    private static final String ROLE_CLAIM = "role";
    private static final int MINIMUM_KEY_BYTES = 32;

    private final SecretKey signingKey;
    private final Duration expiry;

    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiry-minutes:60}") long expiryMinutes) {

        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MINIMUM_KEY_BYTES) {
            throw new IllegalStateException(
                    "app.jwt.secret must be at least " + MINIMUM_KEY_BYTES
                    + " bytes for HS256; got " + keyBytes.length);
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.expiry = Duration.ofMinutes(expiryMinutes);
    }

    /**
     * The subject is the customer's id rather than their email: an email can
     * change, an id cannot, so a token stays valid for the right account.
     */
    public String issue(UUID customerId, CustomerRole role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(customerId.toString())
                .claim(ROLE_CLAIM, role.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expiry)))
                .signWith(signingKey)
                .compact();
    }

    /**
     * @return the verified token's contents
     * @throws InvalidTokenException if the signature, structure or expiry is bad
     */
    public AuthenticatedCustomer verify(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            return new AuthenticatedCustomer(
                    UUID.fromString(claims.getSubject()),
                    CustomerRole.valueOf(claims.get(ROLE_CLAIM, String.class)));

        } catch (JwtException | IllegalArgumentException exception) {
            // Covers a bad signature, a malformed token, an expired token, an
            // unparseable subject and an unknown role. The caller is told only
            // that the token is unusable; the reason is not leaked to clients.
            throw new InvalidTokenException(exception);
        }
    }

    public Duration getExpiry() {
        return expiry;
    }
}
