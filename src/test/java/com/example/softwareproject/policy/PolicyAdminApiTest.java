package com.example.softwareproject.policy;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.customer.CustomerAdminFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Story S-24: an administrator manages policies over HTTP.
 *
 * Exercised through the HTTP layer against the real database, because the
 * things most likely to be wrong here are at the edges: who is allowed in,
 * which status code a rejection produces, and whether a definition's own JSON
 * reaches the codec intact rather than being quietly reshaped by the request
 * mapper.
 *
 * Role separation in general is covered by AuthenticationFlowTest; the two
 * cases here check that these new paths sit behind the same rule rather than
 * re-testing the rule.
 *
 * Written before PolicyAdminController exists.
 */
class PolicyAdminApiTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "a-sufficiently-long-password";
    private static final String POLICIES = "/api/admin/policies";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerAdminFactory adminFactory;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearPolicies() {
        jdbc.update("DELETE FROM policy");
    }

    // ----------------------------------------------------------------- create

    @Test
    @DisplayName("An administrator creates a policy, and it is stored disabled")
    void administratorCreatesAPolicy() throws Exception {
        mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("summer-dresses", 100, false)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("summer-dresses"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.usable").value(true));

        assertEquals(1, count("summer-dresses"));
        assertEquals("BOOST", jdbc.queryForObject(
                "SELECT definition -> 'then' ->> 'action' FROM policy WHERE id = ?",
                String.class, "summer-dresses"));
    }

    @Test
    @DisplayName("Creating a policy that already exists is a conflict")
    void duplicateIdIsRejected() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");

        mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("summer-dresses", 7, false)))
                .andExpect(status().isConflict());

        assertEquals(100, (int) jdbc.queryForObject(
                "SELECT priority FROM policy WHERE id = ?", Integer.class, "summer-dresses"),
                "the existing policy must not be overwritten by a create");
    }

    // ------------------------------------------------------------ access rules

    @Test
    @DisplayName("Creating a policy without a token is unauthorized")
    void unauthenticatedCreateIsRefused() throws Exception {
        mockMvc.perform(post(POLICIES)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("summer-dresses", 100, false)))
                .andExpect(status().isUnauthorized());

        assertEquals(0, count("summer-dresses"));
    }

    @Test
    @DisplayName("A customer cannot create a policy")
    void customerCreateIsRefused() throws Exception {
        String email = unique("customer");
        register(email);

        mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + tokenFor(email))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("summer-dresses", 100, false)))
                .andExpect(status().isForbidden());

        assertEquals(0, count("summer-dresses"));
    }

    // ------------------------------------------------------------- rejections

    @Test
    @DisplayName("A definition naming an unknown field is rejected, with the code")
    void unknownFieldIsRejected() throws Exception {
        String response = mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"bad","name":"bad","scope":"CANDIDATE","type":"HARD",
                                 "priority":10,"enabled":false,
                                 "definition":{
                                   "when":{"all":[{"field":"product.secret_margin",
                                                   "op":"EQ","value":1}]},
                                   "then":{"action":"EXCLUDE"}}}
                                """))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertTrue(response.contains("definition.unknownField"), response);
        assertEquals(0, count("bad"));
    }

    @Test
    @DisplayName("A nested condition group is rejected")
    void nestedGroupIsRejected() throws Exception {
        String response = mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"nested","name":"nested","scope":"CANDIDATE","type":"HARD",
                                 "priority":10,"enabled":false,
                                 "definition":{
                                   "when":{"all":[{"any":[{"field":"product.product_group",
                                                           "op":"EQ","value":"Dresses"}]}]},
                                   "then":{"action":"EXCLUDE"}}}
                                """))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertTrue(response.contains("definition.nestedGroup"), response);
    }

    @Test
    @DisplayName("An unknown key inside the definition is rejected, not ignored")
    void unknownKeyInsideDefinitionIsRejected() throws Exception {
        // The request mapper must hand the definition to the codec intact. If
        // it reshaped it, this typo would be dropped and the policy would be
        // stored with no operator at all.
        String response = mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"typo","name":"typo","scope":"CANDIDATE","type":"HARD",
                                 "priority":10,"enabled":false,
                                 "definition":{
                                   "when":{"all":[{"field":"product.available",
                                                   "operator":"EQ","value":true}]},
                                   "then":{"action":"EXCLUDE"}}}
                                """))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertTrue(response.contains("definition.unknownKey"), response);
    }

    @Test
    @DisplayName("An operator illegal for the field's type is rejected")
    void operatorIncompatibleWithFieldTypeIsRejected() throws Exception {
        // Parses cleanly; product.available is BOOLEAN, so GT is meaningless.
        // This is the semantic stage rejecting what the structural stage let
        // through, over HTTP.
        String response = mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"gt-bool","name":"gt","scope":"CANDIDATE","type":"SOFT",
                                 "priority":10,"enabled":false,
                                 "definition":{
                                   "when":{"all":[{"field":"product.available",
                                                   "op":"GT","value":5}]},
                                   "then":{"action":"BOOST","value":0.2}}}
                                """))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertTrue(response.contains("condition.operator.incompatible"), response);
    }

    @Test
    @DisplayName("A misspelled required field is rejected rather than defaulted")
    void misspelledFieldIsRejected() throws Exception {
        // "priorty" instead of "priority". The request mapper ignores unknown
        // keys, so without a constraint this would store priority 0 — a policy
        // that evaluates in the wrong order and looks fine.
        mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":"typo2","name":"typo","scope":"CANDIDATE","type":"HARD",
                                 "priorty":10,"enabled":false,
                                 "definition":{
                                   "when":{"all":[{"field":"product.available",
                                                   "op":"EQ","value":true}]},
                                   "then":{"action":"EXCLUDE"}}}
                                """))
                .andExpect(status().isBadRequest());

        assertEquals(0, count("typo2"));
    }

    // ----------------------------------------------------------------- update

    @Test
    @DisplayName("An update carrying the current version succeeds and bumps it")
    void updateWithCurrentVersionSucceeds() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");

        mockMvc.perform(put(POLICIES + "/summer-dresses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody(0, 250, true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value(250))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    @DisplayName("An update carrying a stale version is a conflict, and changes nothing")
    void updateWithStaleVersionIsRejected() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");
        // Somebody else saves first.
        mockMvc.perform(put(POLICIES + "/summer-dresses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody(0, 250, false)))
                .andExpect(status().isOk());

        mockMvc.perform(put(POLICIES + "/summer-dresses")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody(0, 999, false)))
                .andExpect(status().isConflict());

        assertEquals(250, (int) jdbc.queryForObject(
                "SELECT priority FROM policy WHERE id = ?", Integer.class, "summer-dresses"),
                "the first edit must survive the rejected one");
    }

    @Test
    @DisplayName("Updating a policy that does not exist is not found")
    void updateOfUnknownPolicyIsNotFound() throws Exception {
        mockMvc.perform(put(POLICIES + "/nothing-here")
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody(0, 10, false)))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------- read

    @Test
    @DisplayName("The list reports a stored policy that cannot be used, with its violations")
    void listReportsUnusablePolicies() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");
        jdbc.update("""
                INSERT INTO policy (id, name, scope, type, priority, enabled, definition)
                VALUES ('hand-edited', 'hand edited', 'CANDIDATE', 'HARD', 10, true, ?::jsonb)
                """, """
                {"when":{"all":[{"field":"product.secret_margin","op":"EQ","value":1}]},
                 "then":{"action":"EXCLUDE"}}
                """);

        String response = mockMvc.perform(get(POLICIES)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // An administrator has to be able to see a broken policy in order to
        // fix it. Dropping it from the list would hide the problem.
        assertTrue(response.contains("hand-edited"), response);
        assertTrue(response.contains("definition.unknownField"), response);
        assertTrue(response.contains("summer-dresses"), response);
    }

    @Test
    @DisplayName("Fetching one policy returns its definition, so that it can be edited")
    void getReturnsTheDefinition() throws Exception {
        // The author's decision (increment 8, phase 3): an edit screen needs
        // the rule it is editing, and PUT requires the whole definition.
        String token = adminToken();
        create(token, "summer-dresses");

        mockMvc.perform(get(POLICIES + "/summer-dresses")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.definition.when.all[0].field").value("product.product_group"))
                .andExpect(jsonPath("$.definition.then.action").value("BOOST"))
                .andExpect(jsonPath("$.definition.then.value").value(0.2));
    }

    @Test
    @DisplayName("A stored policy that cannot be used is returned with its definition as stored")
    void getReturnsAnUnusableDefinitionAsStored() throws Exception {
        // The broken policy is the one an administrator most needs to read:
        // it cannot be fixed without seeing what is wrong with it.
        String token = adminToken();
        jdbc.update("""
                INSERT INTO policy (id, name, scope, type, priority, enabled, definition)
                VALUES ('hand-edited', 'hand edited', 'CANDIDATE', 'HARD', 10, true, ?::jsonb)
                """, """
                {"when":{"all":[{"field":"product.secret_margin","op":"EQ","value":1}]},
                 "then":{"action":"EXCLUDE"}}
                """);

        mockMvc.perform(get(POLICIES + "/hand-edited")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usable").value(false))
                .andExpect(jsonPath("$.definition.when.all[0].field").value("product.secret_margin"));
    }

    @Test
    @DisplayName("The list still carries no definitions")
    void listCarriesNoDefinitions() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");

        mockMvc.perform(get(POLICIES).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("summer-dresses"))
                .andExpect(jsonPath("$[0].definition").doesNotExist());
    }

    @Test
    @DisplayName("Fetching one policy that does not exist is not found")
    void getUnknownPolicyIsNotFound() throws Exception {
        mockMvc.perform(get(POLICIES + "/nothing-here")
                        .header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------- the enable toggle

    /**
     * A dedicated toggle exists because the policy list cannot drive the full
     * update. PolicyResponse carries no definition -- deliberately, since the
     * list is a list -- so a screen with an enable switch has nothing to put
     * in a PUT body. Round-tripping the definition through the browser just to
     * flip a boolean would also mean a bug in the view could rewrite a rule.
     */
    @Test
    @DisplayName("An admin enables a policy without resending its definition")
    void adminEnablesAPolicy() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");

        mockMvc.perform(patch(POLICIES + "/summer-dresses/enabled")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(enabledBody(true, 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.version").value(1));

        assertEquals(true, jdbc.queryForObject(
                "SELECT enabled FROM policy WHERE id = ?", Boolean.class, "summer-dresses"));
    }

    @Test
    @DisplayName("An admin disables a policy")
    void adminDisablesAPolicy() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");
        toggle(token, "summer-dresses", true, 0);

        mockMvc.perform(patch(POLICIES + "/summer-dresses/enabled")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(enabledBody(false, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    @DisplayName("The toggle leaves the stored definition byte for byte identical")
    void togglingDoesNotTouchTheDefinition() throws Exception {
        // The reason this endpoint exists rather than a PUT from the browser.
        String token = adminToken();
        create(token, "summer-dresses");
        String before = definitionOf("summer-dresses");

        toggle(token, "summer-dresses", true, 0);

        assertEquals(before, definitionOf("summer-dresses"));
    }

    @Test
    @DisplayName("A toggle carrying a stale version is a conflict, and changes nothing")
    void toggleWithStaleVersionIsRejected() throws Exception {
        String token = adminToken();
        create(token, "summer-dresses");
        // Somebody else toggles first, taking the policy to version 1.
        toggle(token, "summer-dresses", true, 0);

        mockMvc.perform(patch(POLICIES + "/summer-dresses/enabled")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(enabledBody(false, 0)))
                .andExpect(status().isConflict());

        assertEquals(true, jdbc.queryForObject(
                "SELECT enabled FROM policy WHERE id = ?", Boolean.class, "summer-dresses"),
                "the first toggle must survive the rejected one");
    }

    @Test
    @DisplayName("A customer cannot toggle a policy")
    void customerToggleIsRefused() throws Exception {
        String adminToken = adminToken();
        create(adminToken, "summer-dresses");
        String email = unique("customer");
        register(email);

        mockMvc.perform(patch(POLICIES + "/summer-dresses/enabled")
                        .header("Authorization", "Bearer " + tokenFor(email))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(enabledBody(true, 0)))
                .andExpect(status().isForbidden());

        assertEquals(false, jdbc.queryForObject(
                "SELECT enabled FROM policy WHERE id = ?", Boolean.class, "summer-dresses"));
    }

    @Test
    @DisplayName("Toggling a policy that does not exist is not found")
    void togglingAnUnknownPolicyIsNotFound() throws Exception {
        mockMvc.perform(patch(POLICIES + "/no-such-policy/enabled")
                        .header("Authorization", "Bearer " + adminToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(enabledBody(true, 0)))
                .andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    private void toggle(String token, String id, boolean enabled, int version) throws Exception {
        mockMvc.perform(patch(POLICIES + "/" + id + "/enabled")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(enabledBody(enabled, version)))
                .andExpect(status().isOk());
    }

    private static String enabledBody(boolean enabled, int version) {
        return """
                {"enabled":%s,"version":%d}
                """.formatted(enabled, version);
    }

    private String definitionOf(String policyId) {
        return jdbc.queryForObject(
                "SELECT definition::text FROM policy WHERE id = ?", String.class, policyId);
    }

    private void create(String token, String id) throws Exception {
        mockMvc.perform(post(POLICIES)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(id, 100, false)))
                .andExpect(status().isCreated());
    }

    private static String createBody(String id, int priority, boolean enabled) {
        return """
                {"id":"%s","name":"summer dresses","scope":"CANDIDATE","type":"SOFT",
                 "priority":%d,"enabled":%s,
                 "definition":{
                   "when":{"all":[{"field":"product.product_group","op":"EQ","value":"Dresses"},
                                  {"field":"context.season","op":"EQ","value":"SUMMER"}]},
                   "then":{"action":"BOOST","value":0.2}}}
                """.formatted(id, priority, enabled);
    }

    private static String updateBody(int version, int priority, boolean enabled) {
        return """
                {"name":"summer dresses","scope":"CANDIDATE","type":"SOFT",
                 "priority":%d,"enabled":%s,"version":%d,
                 "definition":{
                   "when":{"all":[{"field":"product.product_group","op":"EQ","value":"Dresses"},
                                  {"field":"context.season","op":"EQ","value":"SUMMER"}]},
                   "then":{"action":"BOOST","value":0.2}}}
                """.formatted(priority, enabled, version);
    }

    private int count(String policyId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM policy WHERE id = ?", Integer.class, policyId);
    }

    private String adminToken() throws Exception {
        String email = unique("admin");
        adminFactory.createAdmin(email, PASSWORD);
        return tokenFor(email);
    }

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
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int start = response.indexOf("\"token\":\"") + 9;
        return response.substring(start, response.indexOf('"', start));
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }
}
