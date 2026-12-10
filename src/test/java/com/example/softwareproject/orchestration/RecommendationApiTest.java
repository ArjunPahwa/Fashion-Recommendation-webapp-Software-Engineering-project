package com.example.softwareproject.orchestration;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.customer.CustomerAdminFactory;
import com.example.softwareproject.policy.Candidate;
import com.example.softwareproject.policy.Condition;
import com.example.softwareproject.policy.ConditionField;
import com.example.softwareproject.policy.ConditionGroup;
import com.example.softwareproject.policy.Policy;
import com.example.softwareproject.policy.PolicyAction;
import com.example.softwareproject.policy.PolicyStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Story S-26: the recommendation endpoint.
 *
 * The orchestrator has been reachable only from a test until now. This is the
 * surface the React frontend calls, so the shape settled here is the shape the
 * demonstration depends on.
 *
 * Two properties are asserted that are easy to leave untested. The endpoint
 * takes no customer id, so one signed-in user cannot read another's
 * recommendations — tested by passing one anyway. And the policy attribution
 * is admin-only, tested in both directions, because "absent for a customer" is
 * the half that fails silently.
 */
class RecommendationApiTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "a-sufficiently-long-password";
    private static final int PRODUCTS = 25;

    /** The single most purchased product, and the only upper-body one. */
    private static final String TOP = "0000000025";
    private static final String SECOND = "0000000024";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerAdminFactory adminFactory;

    @Autowired
    private PolicyStore policies;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void seed() {
        // Order matters: interaction references both customer and product.
        jdbc.update("DELETE FROM policy");
        jdbc.update("DELETE FROM bpr_candidate");
        jdbc.update("DELETE FROM interaction");
        jdbc.update("DELETE FROM customer_profile");
        jdbc.update("DELETE FROM product");
        storeProducts();
    }

    // ------------------------------------------------------------- the basics

    @Test
    @DisplayName("Asking for recommendations without a token is unauthorized")
    void recommendationsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/recommendations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A signed-in customer gets a ranked list with the fields a card needs")
    void aSignedInCustomerGetsRecommendations() throws Exception {
        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].id").value(TOP))
                .andExpect(jsonPath("$.products[0].name").value("Product 25"))
                .andExpect(jsonPath("$.products[0].productGroup").value("Garment Upper body"))
                .andExpect(jsonPath("$.products[1].id").value(SECOND));
    }

    @Test
    @DisplayName("The limit is respected, and capped so one request cannot ask for everything")
    void theLimitIsRespectedAndCapped() throws Exception {
        String token = customerToken();

        mockMvc.perform(get("/api/recommendations?limit=5")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()").value(5));

        mockMvc.perform(get("/api/recommendations?limit=10000")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.length()")
                        .value(Math.min(PRODUCTS, RecommendationController.MAX_LIMIT)));
    }

    @Test
    @DisplayName("A cold-start customer is told the result is degraded, and why")
    void aColdStartCustomerIsToldTheResultIsDegraded() throws Exception {
        // A brand new account has no profile and no BPR row, so two of the
        // three sources are empty. The frontend needs to be able to say so
        // rather than look broken: this is the normal state of a fresh
        // account in the demonstration.
        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.degraded").value(true))
                .andExpect(jsonPath("$.reason").value("SOURCE_EMPTY"))
                .andExpect(jsonPath("$.sourcesUsed[0]")
                        .value(Candidate.Source.POPULARITY.name()))
                .andExpect(jsonPath("$.sourcesEmpty.length()").value(2));
    }

    // --------------------------------------------------- whose recommendations

    @Test
    @DisplayName("A customer id in the query string is ignored: identity comes from the token")
    void aCustomerIdInTheQueryStringIsIgnored() throws Exception {
        // There is no customerId parameter, so passing one changes nothing.
        // Asserted rather than assumed: the day somebody adds that parameter
        // for convenience, any signed-in user can read anyone's
        // recommendations, and this test is what fails.
        String token = customerToken();

        String mine = body(get("/api/recommendations")
                .header("Authorization", "Bearer " + token));
        String forged = body(get("/api/recommendations?customerId=" + UUID.randomUUID())
                .header("Authorization", "Bearer " + token));

        assertEquals(mine, forged);
    }

    // ------------------------------------------------------------ attribution

    @Test
    @DisplayName("A customer is not shown which policies fired")
    void attributionIsHiddenFromACustomer() throws Exception {
        policies.save(excludeUpperBody());

        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applications").doesNotExist());
    }

    @Test
    @DisplayName("An admin is shown every policy that fired, and what it did")
    void attributionIsVisibleToAnAdmin() throws Exception {
        policies.save(excludeUpperBody());

        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applications.length()").value(1))
                .andExpect(jsonPath("$.applications[0].policyId").value("no-upper-body"))
                .andExpect(jsonPath("$.applications[0].productId").value(TOP))
                .andExpect(jsonPath("$.applications[0].effect").value("EXCLUDED"));
    }

    // --------------------------------------------------- the point of it all

    @Test
    @DisplayName("Enabling a policy changes what the endpoint returns, over HTTP")
    void enablingAPolicyChangesWhatTheEndpointReturns() throws Exception {
        // An explicit limit above the fixture size, so the assertion on the
        // list's length is about the policy removing a product rather than
        // about where the default limit happens to cut.
        String token = customerToken();
        String all = "/api/recommendations?limit=" + RecommendationController.MAX_LIMIT;

        mockMvc.perform(get(all).header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.products[0].id").value(TOP))
                .andExpect(jsonPath("$.products.length()").value(PRODUCTS));

        policies.save(excludeUpperBody());

        mockMvc.perform(get(all).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].id").value(SECOND))
                .andExpect(jsonPath("$.products.length()").value(PRODUCTS - 1));
    }

    @Test
    @DisplayName("An overridden cap is shown to an admin and hidden from a customer")
    void overriddenCapsAreAdminOnly() throws Exception {
        // Same rule as the attribution rows: a policy that did nothing has to
        // be visible to whoever can change it, and to nobody else.
        policies.save(cap("loose", 10, 2));
        policies.save(cap("strict", 20, 1));

        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overrides.length()").value(1))
                .andExpect(jsonPath("$.overrides[0].policyId").value("strict"))
                .andExpect(jsonPath("$.overrides[0].limit").value(1));

        mockMvc.perform(get("/api/recommendations")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overrides").doesNotExist());
    }

    private Policy cap(String id, int priority, int limit) {
        return new Policy(id, "at most " + limit + " per group",
                Policy.Scope.POST_RANKING, Policy.Type.HARD, priority, true,
                ConditionGroup.all(new Condition(ConditionField.CONTEXT_REQUEST_TYPE,
                        Condition.Operator.EQ, "HOMEPAGE")),
                new PolicyAction.CapPerCategory(limit));
    }

    // ---------------------------------------------------------------- fixture

    private Policy excludeUpperBody() {
        return new Policy("no-upper-body", "Exclude upper body",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(new Condition(ConditionField.PRODUCT_GROUP,
                        Condition.Operator.EQ, "Garment Upper body")),
                PolicyAction.exclude());
    }

    /**
     * Purchase count rises with the number, so the ranking is the reverse of
     * the ids and the most popular product is unambiguous. Only the top one is
     * upper body, so a policy excluding that group removes exactly the product
     * at the head of the list — the clearest possible before and after.
     */
    private void storeProducts() {
        for (int number = 1; number <= PRODUCTS; number++) {
            jdbc.update("""
                    INSERT INTO product (id, name, product_type, product_group,
                                         colour_group, department, detail_description,
                                         available, purchase_count)
                    VALUES (?, ?, 'Type', ?, 'Black', 'Dept', 'A product.', true, ?)
                    """,
                    String.format("%010d", number),
                    "Product " + number,
                    number == PRODUCTS ? "Garment Upper body" : "Garment Lower body",
                    number);
        }
    }

    private String body(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String adminToken() throws Exception {
        String email = unique("admin");
        adminFactory.createAdmin(email, PASSWORD);
        return tokenFor(email);
    }

    private String customerToken() throws Exception {
        String email = unique("customer");
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
        return tokenFor(email);
    }

    private String tokenFor(String email) throws Exception {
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

    private String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.invalid";
    }
}
