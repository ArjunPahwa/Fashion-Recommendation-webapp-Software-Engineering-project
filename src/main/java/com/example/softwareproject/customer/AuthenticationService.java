package com.example.softwareproject.customer;

import com.example.softwareproject.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Service
public class AuthenticationService {

    /**
     * A real BCrypt hash of a value no one knows, used to spend the same work
     * on an unknown email as on a wrong password.
     *
     * Without this, the unknown-email path returns in microseconds while the
     * wrong-password path spends roughly 100ms in BCrypt. That difference is
     * measurable over the network and lets an attacker enumerate which emails
     * have accounts. Comparing against a dummy hash removes the signal.
     */
    private static final String DUMMY_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final CustomerRepository customers;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthenticationService(
            CustomerRepository customers,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this.customers = customers;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        Optional<Customer> found = customers.findByEmailIgnoreCase(normalizedEmail);

        String hashToCompare = found
                .map(Customer::getPasswordHash)
                .orElse(DUMMY_HASH);

        boolean passwordMatches =
                passwordEncoder.matches(request.password(), hashToCompare);

        // One exception for both failure modes, thrown only after the password
        // comparison has run in either case.
        if (found.isEmpty() || !passwordMatches) {
            throw new InvalidCredentialsException();
        }

        Customer customer = found.get();
        String token = jwtService.issue(customer.getId(), customer.getRole());

        return new LoginResponse(
                token,
                "Bearer",
                jwtService.getExpiry().toSeconds(),
                customer.getId(),
                customer.getRole());
    }
}
