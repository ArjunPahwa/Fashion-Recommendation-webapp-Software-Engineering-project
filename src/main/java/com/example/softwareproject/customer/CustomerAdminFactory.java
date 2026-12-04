package com.example.softwareproject.customer;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Creating an administrator lives here rather than in the seeder so that the
 * Customer constructor and the repository stay package-private to this
 * package. The seeder decides whether to create one; this decides how.
 */
@Service
public class CustomerAdminFactory {

    private final CustomerRepository customers;
    private final PasswordEncoder passwordEncoder;

    public CustomerAdminFactory(
            CustomerRepository customers, PasswordEncoder passwordEncoder) {
        this.customers = customers;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public boolean adminExists() {
        return customers.existsByRole(CustomerRole.ADMIN);
    }

    @Transactional
    public void createAdmin(String email, String rawPassword) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        Customer admin = Customer.createAdmin(
                normalizedEmail, passwordEncoder.encode(rawPassword));
        customers.save(admin);
    }
}
