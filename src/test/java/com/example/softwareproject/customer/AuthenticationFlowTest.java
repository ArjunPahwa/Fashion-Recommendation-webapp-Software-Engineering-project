package com.example.softwareproject.customer;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stories S-03 and S-04: sign-in and role separation, exercised end to end
 * through the HTTP layer against the real database.
 *
 * Registration (S-02) is covered by CustomerRegistrationIntegrationTest,
 * which asserts the stored password hash and the row count as well as the
 * response, so it is not duplicated here. The register() helper below exists
 * only to create an account to log in with.
 */
class AuthenticationFlowTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerAdminFactory adminFactory;

    private static final String PASSWORD = "a-sufficiently-long-password";

    // ------------------------------------------------------------------- login

    @Test
    void loginReturnsAUsableToken() throws Exception {
        String email = unique("login");
        register(email);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void loginIsCaseInsensitiveInTheEmail() throws Exception {
        String email = unique("casing");
        register(email);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(email.toUpperCase(), PASSWORD)))
                .andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndUnknownEmailAreIndistinguishable() throws Exception {
        String email = unique("timing");
        register(email);

        String wrongPassword = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(email, "the-wrong-password-entirely")))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        String unknownEmail = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(unique("nobody"), PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        // Both responses must carry the same error code and message, so that
        // the response body cannot be used to enumerate accounts. Timestamps
        // differ, so compare only the parts that identify the failure.
        assertTrue(wrongPassword.contains("invalid_credentials"));
        assertTrue(unknownEmail.contains("invalid_credentials"));
        assertEquals(extractMessage(wrongPassword), extractMessage(unknownEmail));
    }

    // -------------------------------------------------------------------- RBAC

    @Test
    void protectedEndpointRefusesAnAbsentToken() throws Exception {
        mockMvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpointRefusesAGarbageToken() throws Exception {
        mockMvc.perform(get("/api/me").header("Authorization", "Bearer not.a.real.token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpointAcceptsAValidToken() throws Exception {
        String email = unique("me");
        register(email);
        String token = tokenFor(email);

        mockMvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void customerIsRefusedAnAdminEndpoint() throws Exception {
        String email = unique("notadmin");
        register(email);
        String token = tokenFor(email);

        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminIsAllowedAnAdminEndpoint() throws Exception {
        String email = unique("admin");
        adminFactory.createAdmin(email, PASSWORD);
        String token = tokenFor(email);

        mockMvc.perform(get("/api/admin/ping").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void adminIsAlsoAllowedCustomerEndpoints() throws Exception {
        String email = unique("adminme");
        adminFactory.createAdmin(email, PASSWORD);
        String token = tokenFor(email);

        mockMvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    // ----------------------------------------------------------------- helpers

    private void register(String email) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","shoppingFor":"Ladieswear"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
    }

    private String tokenFor(String email) throws Exception {
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return extractToken(response);
    }

    private static String body(String email, String password) {
        return """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);
    }

    private static String extractToken(String json) {
        int start = json.indexOf("\"token\":\"") + 9;
        return json.substring(start, json.indexOf('"', start));
    }

    private static String extractMessage(String json) {
        int start = json.indexOf("\"message\":\"") + 11;
        return json.substring(start, json.indexOf('"', start));
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }
}
