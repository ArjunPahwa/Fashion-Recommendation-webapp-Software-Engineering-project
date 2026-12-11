package com.example.softwareproject.customer;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.nio.charset.StandardCharsets;

public record RegistrationRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 12, max = 72) String password,
        // Required, by the author's decision: it is the point of the feature.
        @NotNull @Pattern(regexp = ShoppingFor.PATTERN, message = ShoppingFor.MESSAGE)
        String shoppingFor,
        // Optional, by the author's decision: policies can read it, nothing
        // needs it. 16 is the dataset's membership floor.
        @Min(16) @Max(120) Integer age) {

    @AssertTrue(message = "password must be at most 72 UTF-8 bytes")
    public boolean isPasswordWithinBcryptLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
