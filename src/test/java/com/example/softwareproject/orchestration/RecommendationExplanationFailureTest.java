package com.example.softwareproject.orchestration;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.explanation.ExplanationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Defect 27: explanations never block a recommendation response (CLAUDE.md
 * section 7), and that includes failing. Starting generation runs inside the
 * request and queries the database; if it fails, the recommendations were
 * already computed and are still returned.
 *
 * A class of its own because it replaces the explanation service with one
 * that fails, which would change every other test in RecommendationApiTest.
 * The failure is simulated because no real one can be caused on demand: the
 * queries it stands for read rows the request has just read.
 */
class RecommendationExplanationFailureTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "a-sufficiently-long-password";

    @MockitoBean
    private ExplanationService explanations;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM policy");
        jdbc.update("DELETE FROM bpr_candidate");
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM product");
        for (int number = 1; number <= 5; number++) {
            jdbc.update("""
                    INSERT INTO product (id, name, product_type, product_group,
                                         colour_group, department, detail_description,
                                         available, purchase_count)
                    VALUES (?, ?, 'Type', 'Garment Lower body', 'Black', 'Dept', 'A product.', true, ?)
                    """, String.format("%010d", number), "Product " + number, number);
        }
    }

    @Test
    @DisplayName("Explanations failing to start still returns the recommendations (defect 27)")
    void explanationFailureDoesNotFailTheRequest() throws Exception {
        when(explanations.start(any(), any()))
                .thenThrow(new DataAccessResourceFailureException("connection lost"));

        mockMvc.perform(get("/api/recommendations").header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(5))
                .andExpect(jsonPath("$.explanationStatus").doesNotExist());
    }

    private String customerToken() throws Exception {
        String email = "customer-" + UUID.randomUUID() + "@example.invalid";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","shoppingFor":"Ladieswear"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int start = response.indexOf("\"token\":\"") + 9;
        return response.substring(start, response.indexOf('"', start));
    }
}
