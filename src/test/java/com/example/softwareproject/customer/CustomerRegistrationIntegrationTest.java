package com.example.softwareproject.customer;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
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
                "{\"email\":\"%s\",\"password\":\"%s\",\"shoppingFor\":\"Ladieswear\"%s}",
                email, password, role == null ? "" : ",\"role\":\"" + role + "\"");
        return raw(body);
    }

    private ResultActions raw(String body) throws Exception {
        return http.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    // ---------------------------------------- shopping-for and age (increment 9)

    private static String email() {
        return "shopper-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    @DisplayName("Registration stores what the customer shops for, and their age")
    void registrationStoresShoppingForAndAge() throws Exception {
        String email = email();

        raw("""
                {"email":"%s","password":"valid-password-123","shoppingFor":"Menswear","age":30}
                """.formatted(email)).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT shopping_for FROM customer WHERE email = ?",
                String.class, email)).isEqualTo("Menswear");
        assertThat(jdbc.queryForObject("SELECT age FROM customer WHERE email = ?",
                Integer.class, email)).isEqualTo(30);
    }

    @Test
    @DisplayName("Age is optional, and absent is stored as null")
    void ageIsOptional() throws Exception {
        String email = email();

        raw("""
                {"email":"%s","password":"valid-password-123","shoppingFor":"Baby/Children"}
                """.formatted(email)).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT age FROM customer WHERE email = ?",
                Integer.class, email)).isNull();
    }

    @Test
    @DisplayName("Shopping-for is required, by the author's decision")
    void shoppingForIsRequired() throws Exception {
        raw("""
                {"email":"%s","password":"valid-password-123"}
                """.formatted(email()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.shoppingFor").exists());
    }

    @Test
    @DisplayName("Shopping-for must be one of the five index groups")
    void shoppingForMustBeAnIndexGroup() throws Exception {
        raw("""
                {"email":"%s","password":"valid-password-123","shoppingFor":"Unisex"}
                """.formatted(email()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.shoppingFor").exists());
    }

    @Test
    @DisplayName("Age outside 16 to 120 is refused")
    void ageIsBounded() throws Exception {
        for (int age : new int[] {15, 121}) {
            raw("""
                    {"email":"%s","password":"valid-password-123","shoppingFor":"Sport","age":%d}
                    """.formatted(email(), age))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.details.age").exists());
        }
    }
}
