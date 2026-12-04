package com.example.softwareproject.customer;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CustomerRegistrationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc http;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void registrationCreatesCustomerWithHashedPasswordAndCustomerRole() throws Exception {
        String email = "register-" + UUID.randomUUID() + "@example.com";
        String password = "valid-password-123";

        register(email, password, "ADMIN")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        String passwordHash = jdbc.queryForObject(
                "SELECT password_hash FROM customer WHERE email = ?",
                String.class, email);
        assertThat(passwordHash).isNotEqualTo(password)
                .matches("^\\$2[aby]\\$.{56}$");
    }

    @Test
    void registrationRejectsShortPasswords() throws Exception {
        register("short-password@example.com", "too-short")
                .andExpect(status().isBadRequest());
    }

    @Test
    void registrationRejectsPasswordsBeyondBcryptByteLimit() throws Exception {
        register("long-password@example.com", "é".repeat(37))
                .andExpect(status().isBadRequest());
    }

    @Test
    void registrationRejectsInvalidEmailAddresses() throws Exception {
        register("not-an-email", "valid-password-123")
                .andExpect(status().isBadRequest());
    }

    @Test
    void registrationRejectsDuplicateEmailWithoutCreatingAnotherCustomer() throws Exception {
        String email = "duplicate-" + UUID.randomUUID() + "@example.com";

        register(email, "valid-password-123").andExpect(status().isCreated());
        register(email.toUpperCase(Locale.ROOT), "valid-password-123")
                .andExpect(status().isConflict());
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM customer WHERE lower(email) = lower(?)",
                Integer.class, email);
        assertThat(count).isEqualTo(1);
    }

    private ResultActions register(String email, String password) throws Exception {
        return register(email, password, null);
    }

    private ResultActions register(String email, String password, String role) throws Exception {
        String body = String.format(
                "{\"email\":\"%s\",\"password\":\"%s\"%s}",
                email, password, role == null ? "" : ",\"role\":\"" + role + "\"");
        return http.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
