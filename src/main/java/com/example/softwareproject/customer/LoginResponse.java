package com.example.softwareproject.customer;

import java.util.UUID;

public record LoginResponse(
        String token,
        String tokenType,
        long expiresInSeconds,
        UUID customerId,
        CustomerRole role) {
}
