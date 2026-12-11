package com.example.softwareproject.customer;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class CustomerRegistrationService {

    private final CustomerRepository customers;
    private final PasswordEncoder passwordEncoder;

    public CustomerRegistrationService(
            CustomerRepository customers, PasswordEncoder passwordEncoder) {
        this.customers = customers;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public RegistrationResponse register(RegistrationRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);

        if (customers.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateEmailException();
        }

        Customer customer = Customer.register(
                normalizedEmail, passwordEncoder.encode(request.password()));
        customer.stateShoppingFor(request.shoppingFor());
        customer.recordAge(request.age());

        try {
            return RegistrationResponse.from(customers.saveAndFlush(customer));

        } catch (DataIntegrityViolationException exception) {
            // The check above is a read and the save is a write, so two
            // concurrent registrations of one email can both pass the check.
            // The unique index on lower(email) is what actually enforces
            // uniqueness; without this catch the loser of the race would get a
            // 500 instead of the 409 the API promises.
            //
            // saveAndFlush rather than save: the constraint must fail inside
            // this try block, not later when the transaction commits.
            throw new DuplicateEmailException();
        }
    }
}
