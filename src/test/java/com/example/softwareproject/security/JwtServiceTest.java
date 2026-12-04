package com.example.softwareproject.security;

import com.example.softwareproject.customer.CustomerRole;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for token issue and verification. No Spring context and no
 * database: the service is plain Java with its configuration passed in.
 */
class JwtServiceTest {

    private static final String SECRET =
            "test-secret-that-is-long-enough-for-hs256-0123456789";

    private final JwtService jwtService = new JwtService(SECRET, 60);

    @Test
    void issuedTokenVerifiesBackToTheSameIdentity() {
        UUID id = UUID.randomUUID();

        String token = jwtService.issue(id, CustomerRole.ADMIN);
        AuthenticatedCustomer verified = jwtService.verify(token);

        assertEquals(id, verified.id());
        assertEquals(CustomerRole.ADMIN, verified.role());
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        String foreignToken = new JwtService(
                "a-completely-different-secret-also-long-enough-12345", 60)
                .issue(UUID.randomUUID(), CustomerRole.CUSTOMER);

        assertThrows(InvalidTokenException.class, () -> jwtService.verify(foreignToken));
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = jwtService.issue(UUID.randomUUID(), CustomerRole.CUSTOMER);

        // Flip the final character of the signature.
        char last = token.charAt(token.length() - 1);
        String tampered = token.substring(0, token.length() - 1)
                + (last == 'A' ? 'B' : 'A');

        assertThrows(InvalidTokenException.class, () -> jwtService.verify(tampered));
    }

    @Test
    void expiredTokenIsRejected() {
        // A negative expiry produces a token whose expiration is already past.
        JwtService alreadyExpired = new JwtService(SECRET, -1);
        String token = alreadyExpired.issue(UUID.randomUUID(), CustomerRole.CUSTOMER);

        assertThrows(InvalidTokenException.class, () -> jwtService.verify(token));
    }

    @Test
    void malformedTokenIsRejected() {
        assertThrows(InvalidTokenException.class, () -> jwtService.verify("not.a.token"));
    }

    @Test
    void shortSecretIsRefusedAtConstruction() {
        assertThrows(IllegalStateException.class, () -> new JwtService("too-short", 60));
    }
}
