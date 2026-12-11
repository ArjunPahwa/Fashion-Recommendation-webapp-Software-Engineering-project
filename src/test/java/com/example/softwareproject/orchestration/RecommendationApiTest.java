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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

        // explanationStatus is left out of the comparison: the first request
        // starts generation and the second may find it finished, which is a
        // change in time, not in whose recommendations these are.
        assertEquals(withoutExplanationStatus(mine), withoutExplanationStatus(forged));
    }

    private static String withoutExplanationStatus(String body) {
        return body.replaceAll(",?\"explanationStatus\":\"[A-Z]+\"", "");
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
    @DisplayName("What a customer shops for reaches the policy engine on a real request")
    void shoppingForReachesThePolicyEngine() throws Exception {
        String email = unique("menswear");
        String token = registered(email);
        jdbc.update("UPDATE customer SET shopping_for = 'Menswear' WHERE email = ?", email);
        policies.save(new Policy("menswear-only", "Menswear shoppers see Menswear",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(
                        new Condition(ConditionField.USER_SHOPPING_FOR, Condition.Operator.EQ, "Menswear"),
                        new Condition(ConditionField.PRODUCT_INDEX_GROUP, Condition.Operator.NEQ, "Menswear")),
                PolicyAction.exclude()));

        mockMvc.perform(get("/api/recommendations?limit=" + RecommendationController.MAX_LIMIT)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].id").value(SECOND))
                .andExpect(jsonPath("$.products.length()").value(PRODUCTS - 1));
    }

    @Test
    @DisplayName("The seeded Menswear policy arrives disabled and valid, and enabling it conditions a Menswear shopper")
    void seededMenswearPolicy() throws Exception {
        // Increment 9, step 5: the rule is a policy an administrator can see,
        // switch on and switch off, not code in the orchestrator.
        applyV12();
        String admin = adminToken();
        String email = unique("menswear");
        String shopper = registered(email);
        jdbc.update("UPDATE customer SET shopping_for = 'Menswear' WHERE email = ?", email);
        String all = "/api/recommendations?limit=" + RecommendationController.MAX_LIMIT;

        mockMvc.perform(get("/api/admin/policies/menswear-only").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.usable").value(true))
                .andExpect(jsonPath("$.type").value("HARD"))
                .andExpect(jsonPath("$.definition.when.all[0].field").value("user.shopping_for"))
                .andExpect(jsonPath("$.definition.when.all[1].field").value("product.index_group"));
        mockMvc.perform(get(all).header("Authorization", "Bearer " + shopper))
                .andExpect(jsonPath("$.products[0].id").value(TOP));

        mockMvc.perform(patch("/api/admin/policies/menswear-only/enabled")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"version\":0}"))
                .andExpect(status().isOk());

        mockMvc.perform(get(all).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.products[0].id").value(TOP));
        mockMvc.perform(get(all).header("Authorization", "Bearer " + shopper))
                .andExpect(jsonPath("$.products[0].id").value(SECOND))
                .andExpect(jsonPath("$.products.length()").value(PRODUCTS - 1));
    }

    @Test
    @DisplayName("The second seeded policy excludes products whose index group is unknown (defect 51)")
    void seededUnknownIndexGroupPolicy() throws Exception {
        // A condition on a missing value is false, so menswear-only's NEQ
        // keeps a product with no index group: on a catalogue imported before
        // V11 it would exclude nothing. The author's fix: a NOT_EXISTS
        // operator and a second seeded policy, enabled with the first.
        applyV12();
        jdbc.update("UPDATE product SET index_group = NULL WHERE id = ?", UNKNOWN_GROUP);
        String admin = adminToken();
        String email = unique("menswear-unknown");
        String shopper = registered(email);
        jdbc.update("UPDATE customer SET shopping_for = 'Menswear' WHERE email = ?", email);
        String all = "/api/recommendations?limit=" + RecommendationController.MAX_LIMIT;

        mockMvc.perform(get("/api/admin/policies/menswear-only-unknown-group")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.usable").value(true))
                .andExpect(jsonPath("$.type").value("HARD"))
                .andExpect(jsonPath("$.definition.when.all[1].op").value("NOT_EXISTS"));

        enable(admin, "menswear-only");
        mockMvc.perform(get(all).header("Authorization", "Bearer " + shopper))
                .andExpect(jsonPath("$.products.length()").value(PRODUCTS - 1));

        enable(admin, "menswear-only-unknown-group");
        mockMvc.perform(get(all).header("Authorization", "Bearer " + shopper))
                .andExpect(jsonPath("$.products.length()").value(PRODUCTS - 2))
                .andExpect(jsonPath("$.products[?(@.id == '" + UNKNOWN_GROUP + "')]").isEmpty());
    }

    private static final String UNKNOWN_GROUP = "0000000001";

    private void enable(String admin, String policyId) throws Exception {
        mockMvc.perform(patch("/api/admin/policies/" + policyId + "/enabled")
                        .header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"version\":0}"))
                .andExpect(status().isOk());
    }

    /** Runs the migration's own SQL, as JobAdminApiTest does for V10. */
    private void applyV12() throws java.io.IOException {
        jdbc.execute(java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/resources/db/migration/V12__seed_menswear_policy.sql")));
    }

    @Test
    @DisplayName("A customer's age reaches the policy engine on a real request")
    void ageReachesThePolicyEngine() throws Exception {
        String email = unique("young");
        String token = registered(email);
        jdbc.update("UPDATE customer SET age = 22 WHERE email = ?", email);
        policies.save(new Policy("under-25-no-ladieswear", "Test rule",
                Policy.Scope.CANDIDATE, Policy.Type.HARD, 10, true,
                ConditionGroup.all(
                        new Condition(ConditionField.USER_AGE, Condition.Operator.LT, 25),
                        new Condition(ConditionField.PRODUCT_INDEX_GROUP, Condition.Operator.EQ, "Ladieswear")),
                PolicyAction.exclude()));

        mockMvc.perform(get("/api/recommendations?limit=" + RecommendationController.MAX_LIMIT)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[0].id").value(SECOND));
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

    // ----------------------------------------------------------- explanations

    @Test
    @DisplayName("A recommendation response does not wait for explanations")
    void explanationsArePendingOnTheResponse() throws Exception {
        // explanation-validator.md section 6: generation takes seconds and
        // the budget is 500 ms, so a fresh request can only say PENDING.
        mockMvc.perform(get("/api/recommendations?limit=3")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.explanationStatus").value("PENDING"));
    }

    @Test
    @DisplayName("With the model unreachable, explanations arrive as templates and say why")
    void unreachableModelGivesTemplates() throws Exception {
        // The test configuration points Ollama at a port nothing listens on.
        String email = unique("customer");
        String token = register(email);
        UUID id = idOf(email);
        purchase(id, TOP);
        purchase(id, TOP);

        String url = "/api/recommendations/explanations?products=" + TOP + "," + SECOND;
        String body = awaitReady(token, url);

        assertTrue(body.contains("\"source\":\"TEMPLATE\""), body);
        assertTrue(body.contains("\"reason\":\"LLM_UNAVAILABLE\""), body);
        assertTrue(body.contains("Previous purchases recorded: 2 in Black"),
                "evidence counts purchases, so two purchases of a Black product count twice: " + body);
        assertTrue(body.indexOf(TOP) < body.indexOf(SECOND), "the order asked for is kept: " + body);

        assertEquals(2, jdbc.queryForObject("""
                SELECT count(*) FROM explanation_attempt
                 WHERE customer_id = ? AND outcome = 'TIMEOUT'
                """, Integer.class, id), "the attempt metrics are written, timeouts included");
    }

    @Test
    @DisplayName("Explanations are refused for an unknown product, none, or too many")
    void explanationRequestsAreValidated() throws Exception {
        String token = customerToken();

        mockMvc.perform(get("/api/recommendations/explanations?products=nope")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/recommendations/explanations?products=")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());

        String tooMany = String.join(",", java.util.Collections.nCopies(51, TOP));
        mockMvc.perform(get("/api/recommendations/explanations?products=" + tooMany)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/recommendations/explanations?products=" + TOP))
                .andExpect(status().isUnauthorized());
    }

    private String awaitReady(String token, String url) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        String body;
        do {
            body = body(get(url).header("Authorization", "Bearer " + token));
            if (body.contains("\"status\":\"READY\"")) {
                return body;
            }
            Thread.sleep(50);
        } while (System.currentTimeMillis() < deadline);
        throw new AssertionError("explanations never became READY: " + body);
    }

    private String register(String email) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","shoppingFor":"Ladieswear"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
        return tokenFor(email);
    }

    private UUID idOf(String email) {
        return jdbc.queryForObject("SELECT id FROM customer WHERE email = ?", UUID.class,
                email.toLowerCase(java.util.Locale.ROOT));
    }

    private void purchase(UUID customer, String product) {
        jdbc.update("""
                INSERT INTO interaction (customer_id, product_id, kind, occurred_at, source)
                VALUES (?, ?, 'PURCHASE', now(), 'LIVE')
                """, customer, product);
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
                                         available, purchase_count, index_group)
                    VALUES (?, ?, 'Type', ?, 'Black', 'Dept', 'A product.', true, ?, ?)
                    """,
                    String.format("%010d", number),
                    "Product " + number,
                    number == PRODUCTS ? "Garment Upper body" : "Garment Lower body",
                    number,
                    // The top product is the only Ladieswear one, for the
                    // shopping-for tests' before and after.
                    number == PRODUCTS ? "Ladieswear" : "Menswear");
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
        return registered(unique("customer"));
    }

    private String registered(String email) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","shoppingFor":"Ladieswear"}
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
