package com.example.softwareproject.customer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * No @Email or length constraints beyond a sane maximum: rejecting a malformed
 * email at login with a 400 would tell an attacker which inputs are even
 * candidates. Every bad credential gets the same 401.
 */
public record LoginRequest(
        @NotBlank @Size(max = 254) String email,
        @NotBlank @Size(max = 200) String password) {
}
