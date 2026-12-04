package com.example.softwareproject.customer;

import java.util.UUID;

public record RegistrationResponse(UUID id, String email, CustomerRole role) {

    static RegistrationResponse from(Customer customer) {
        return new RegistrationResponse(
                customer.getId(), customer.getEmail(), customer.getRole());
    }
}
