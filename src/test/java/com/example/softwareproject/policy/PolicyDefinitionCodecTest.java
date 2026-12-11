package com.example.softwareproject.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reading and writing the stored JSON definition, from
 * docs/design/policy-engine.md section 3 and the remaining schema rows of its
 * section 9 test table.
 *
 * Written before the implementation exists. No Spring context and no database:
 * the codec is plain Java.
 *
 * Part of story S-21.
 */
class PolicyDefinitionCodecTest {

    private final PolicyDefinitionCodec codec = new PolicyDefinitionCodec();

    // ------------------------------------------------------------- round trips

    @Test
    @DisplayName("A definition survives a write and a read unchanged")
    void simpleDefinitionRoundTrips() {
        PolicyDefinition original = new PolicyDefinition(
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, "Dresses")),
                PolicyAction.boost(0.2));

        PolicyDefinitionCodec.ParseResult result = codec.read(codec.write(original));

        assertTrue(result.ok(), result.codes().toString());
        assertEquals(original, result.definition());
    }

    @Test
    @DisplayName("An any-group with several conditions round-trips in order")
    void anyGroupRoundTrips() {
        PolicyDefinition original = new PolicyDefinition(
                ConditionGroup.any(
                        new Condition(ConditionField.PRODUCT_GROUP,
                                Condition.Operator.EQ, "Dresses"),
                        new Condition(ConditionField.CONTEXT_SEASON,
                                Condition.Operator.EQ, "SUMMER")),
                PolicyAction.exclude());

        PolicyDefinitionCodec.ParseResult result = codec.read(codec.write(original));

        assertTrue(result.ok(), result.codes().toString());
        assertEquals(ConditionGroup.Mode.ANY, result.definition().when().mode());
        assertEquals(2, result.definition().when().conditions().size());
        assertEquals(ConditionField.PRODUCT_GROUP,
                result.definition().when().conditions().get(0).field());
    }

    @Test
    @DisplayName("Value types survive the round trip")
    void valueTypesRoundTrip() {
        PolicyDefinition original = new PolicyDefinition(
                ConditionGroup.all(
                        new Condition(ConditionField.PRODUCT_AVAILABLE,
                                Condition.Operator.EQ, true),
                        new Condition(ConditionField.CANDIDATE_SOURCE_RANK,
                                Condition.Operator.LTE, 10),
                        new Condition(ConditionField.PRODUCT_COLOUR_GROUP,
                                Condition.Operator.EXISTS, null)),
                PolicyAction.penalize(0.35));

        PolicyDefinitionCodec.ParseResult result = codec.read(codec.write(original));

        assertTrue(result.ok(), result.codes().toString());
        List<Condition> conditions = result.definition().when().conditions();
        assertEquals(Boolean.TRUE, conditions.get(0).value());
        assertTrue(conditions.get(1).value() instanceof Number,
                "a numeric value must not come back as a string");
        assertEquals(10, ((Number) conditions.get(1).value()).intValue());
        assertEquals(null, conditions.get(2).value());
        assertEquals(PolicyAction.penalize(0.35), result.definition().then());
    }

    @Test
    @DisplayName("An IN list round-trips with its element types")
    void inListRoundTrips() {
        PolicyDefinition original = new PolicyDefinition(
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.IN,
                        List.of("Dresses", "Trousers"))),
                PolicyAction.exclude());

        PolicyDefinitionCodec.ParseResult result = codec.read(codec.write(original));

        assertTrue(result.ok(), result.codes().toString());
        assertEquals(List.of("Dresses", "Trousers"),
                result.definition().when().conditions().get(0).value());
    }

    // ------------------------------------------------- the stored wire format

    @Test
    @DisplayName("A field is written by its wire name, not its enum constant name")
    void fieldIsWrittenByWireName() {
        // Stored policies must survive a rename of a Java enum constant, so
        // the JSON carries product.product_group rather than PRODUCT_GROUP.
        String json = codec.write(new PolicyDefinition(
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_GROUP, Condition.Operator.EQ, "Dresses")),
                PolicyAction.exclude()));

        assertTrue(json.contains("product.product_group"),
                "expected the wire name in: " + json);
        assertFalse(json.contains("PRODUCT_GROUP"),
                "the enum constant name must not reach the stored JSON: " + json);
    }

    @Test
    @DisplayName("Hand-written JSON in the documented shape is accepted")
    void documentedShapeIsAccepted() {
        // Exactly the example in policy-engine.md section 3. An administrator
        // writing this by hand must get a working policy.
        String json = """
                {
                  "when": {
                    "all": [
                      { "field": "product.product_group", "op": "EQ", "value": "Dresses" },
                      { "field": "context.season", "op": "EQ", "value": "SUMMER" }
                    ]
                  },
                  "then": { "action": "BOOST", "value": 0.20 }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertTrue(result.ok(), result.codes().toString());
        assertEquals(ConditionGroup.Mode.ALL, result.definition().when().mode());
        assertEquals(PolicyAction.boost(0.20), result.definition().then());
    }

    @Test
    @DisplayName("The increment 9 fields are read by their wire names")
    void shoppingForFieldsAreRead() {
        PolicyDefinitionCodec.ParseResult result = codec.read("""
                {"when":{"all":[
                   {"field":"user.shopping_for","op":"EQ","value":"Menswear"},
                   {"field":"user.age","op":"GTE","value":18},
                   {"field":"product.index_group","op":"NEQ","value":"Menswear"}]},
                 "then":{"action":"EXCLUDE"}}
                """);

        assertTrue(result.ok(), result.codes().toString());
        assertEquals(List.of(ConditionField.USER_SHOPPING_FOR, ConditionField.USER_AGE,
                        ConditionField.PRODUCT_INDEX_GROUP),
                result.definition().when().conditions().stream().map(Condition::field).toList());
    }

    @Test
    @DisplayName("NOT_EXISTS is read by its wire name and written without a value")
    void notExistsRoundTrips() {
        PolicyDefinitionCodec.ParseResult result = codec.read("""
                {"when":{"all":[{"field":"product.index_group","op":"NOT_EXISTS"}]},
                 "then":{"action":"EXCLUDE"}}
                """);

        assertTrue(result.ok(), result.codes().toString());
        assertEquals(Condition.Operator.NOT_EXISTS, result.definition().when().conditions().get(0).operator());
        assertTrue(!codec.write(result.definition()).contains("\"value\""));
    }

    // ---------------------------------------------------------------- refusals

    @Test
    @DisplayName("A nested condition group is rejected")
    void nestedConditionGroupIsRejected() {
        // The Java type makes nesting unrepresentable, so this is the only
        // layer where it can be refused at all.
        String json = """
                {
                  "when": {
                    "all": [
                      { "any": [
                        { "field": "product.product_group", "op": "EQ", "value": "Dresses" }
                      ]}
                    ]
                  },
                  "then": { "action": "EXCLUDE" }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertFalse(result.ok());
        assertTrue(result.hasCode("definition.nestedGroup"), result.codes().toString());
    }

    @Test
    @DisplayName("An unknown field name is rejected")
    void unknownFieldIsRejected() {
        String json = """
                {
                  "when": { "all": [
                    { "field": "product.secret_margin", "op": "EQ", "value": 1 } ] },
                  "then": { "action": "EXCLUDE" }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertTrue(result.hasCode("definition.unknownField"), result.codes().toString());
    }

    @Test
    @DisplayName("An unknown operator is rejected")
    void unknownOperatorIsRejected() {
        String json = """
                {
                  "when": { "all": [
                    { "field": "product.product_group", "op": "MATCHES", "value": "Dr.*" } ] },
                  "then": { "action": "EXCLUDE" }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertTrue(result.hasCode("definition.unknownOperator"), result.codes().toString());
    }

    @Test
    @DisplayName("An unknown action is rejected")
    void unknownActionIsRejected() {
        String json = """
                {
                  "when": { "all": [
                    { "field": "product.available", "op": "EQ", "value": true } ] },
                  "then": { "action": "DELETE_PRODUCT" }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertTrue(result.hasCode("definition.unknownAction"), result.codes().toString());
    }

    @Test
    @DisplayName("A group that is neither all nor any is rejected")
    void groupWithoutModeIsRejected() {
        String json = """
                {
                  "when": { "some": [
                    { "field": "product.available", "op": "EQ", "value": true } ] },
                  "then": { "action": "EXCLUDE" }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertTrue(result.hasCode("definition.groupMode"), result.codes().toString());
    }

    @Test
    @DisplayName("A group holding both all and any is rejected")
    void groupWithBothModesIsRejected() {
        String json = """
                {
                  "when": {
                    "all": [ { "field": "product.available", "op": "EQ", "value": true } ],
                    "any": [ { "field": "product.in_wishlist", "op": "EQ", "value": true } ]
                  },
                  "then": { "action": "EXCLUDE" }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertTrue(result.hasCode("definition.groupMode"), result.codes().toString());
    }

    @Test
    @DisplayName("A missing when is rejected")
    void missingWhenIsRejected() {
        PolicyDefinitionCodec.ParseResult result = codec.read(
                "{ \"then\": { \"action\": \"EXCLUDE\" } }");

        assertTrue(result.hasCode("definition.whenMissing"), result.codes().toString());
    }

    @Test
    @DisplayName("A missing then is rejected")
    void missingThenIsRejected() {
        PolicyDefinitionCodec.ParseResult result = codec.read("""
                { "when": { "all": [
                  { "field": "product.available", "op": "EQ", "value": true } ] } }
                """);

        assertTrue(result.hasCode("definition.thenMissing"), result.codes().toString());
    }

    @Test
    @DisplayName("An unknown key is rejected rather than ignored")
    void unknownKeyIsRejected() {
        // An ignored typo is a rule that silently does not work. Stored
        // policies are hand-authored, so a misspelled key must be refused at
        // the point it is written, not discovered when a recommendation looks
        // wrong.
        String json = """
                {
                  "when": { "all": [
                    { "field": "product.available", "operator": "EQ", "value": true } ] },
                  "then": { "action": "EXCLUDE" }
                }
                """;

        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertFalse(result.ok(), "operator should have been op; the key must not be ignored");
    }

    // ------------------------------------------- the actions with other shapes

    @Test
    @DisplayName("A source action round-trips with its list of sources")
    void sourceActionRoundTrips() {
        PolicyDefinition original = new PolicyDefinition(
                ConditionGroup.all(new Condition(
                        ConditionField.USER_INTERACTION_COUNT, Condition.Operator.EQ, 0)),
                PolicyAction.disableSource(List.of(
                        Candidate.Source.VISUAL, Candidate.Source.BPR)));

        String json = codec.write(original);
        PolicyDefinitionCodec.ParseResult result = codec.read(json);

        assertTrue(result.ok(), result.codes().toString());
        assertEquals(original, result.definition());
        assertTrue(json.contains("[\"VISUAL\",\"BPR\"]"), json);
    }

    @Test
    @DisplayName("A category cap round-trips as a whole number")
    void categoryCapRoundTrips() {
        PolicyDefinition original = new PolicyDefinition(
                ConditionGroup.all(new Condition(
                        ConditionField.PRODUCT_AVAILABLE, Condition.Operator.EQ, true)),
                PolicyAction.capPerCategory(3));

        String json = codec.write(original);

        assertEquals(original, codec.read(json).definition());
        assertTrue(json.contains("\"value\":3"), json);
    }

    @Test
    @DisplayName("EXCLUDE carrying a value is rejected here, the only place it can be offered")
    void excludeWithValueIsRejected() {
        // PolicyAction.Exclude has no field for a value, so this stopped
        // being something the validator could check. JSON can still carry
        // one, which makes this boundary the last place the rule lives.
        PolicyDefinitionCodec.ParseResult result = codec.read(JSON_EXCLUDE_WITH_VALUE);

        assertTrue(result.hasCode("definition.actionValueForbidden"),
                result.codes().toString());
    }

    @Test
    @DisplayName("An unknown source name is rejected")
    void unknownSourceIsRejected() {
        PolicyDefinitionCodec.ParseResult result = codec.read(JSON_UNKNOWN_SOURCE);

        assertTrue(result.hasCode("definition.unknownSource"), result.codes().toString());
    }

    @Test
    @DisplayName("A source action whose value is not an array is rejected")
    void sourcesMustBeAnArray() {
        PolicyDefinitionCodec.ParseResult result = codec.read(JSON_SOURCES_NOT_ARRAY);

        assertTrue(result.hasCode("definition.actionValueType"), result.codes().toString());
    }

    @Test
    @DisplayName("A fractional category cap is rejected")
    void fractionalCapIsRejected() {
        PolicyDefinitionCodec.ParseResult result = codec.read(JSON_FRACTIONAL_CAP);

        assertTrue(result.hasCode("definition.actionValueType"), result.codes().toString());
    }

    @Test
    @DisplayName("A boost with no value is rejected")
    void boostNeedsAValue() {
        PolicyDefinitionCodec.ParseResult result = codec.read(JSON_BOOST_NO_VALUE);

        assertTrue(result.hasCode("definition.actionValueRequired"), result.codes().toString());
    }

    private static final String JSON_EXCLUDE_WITH_VALUE = """
            {"when":{"all":[{"field":"product.available","op":"EQ","value":true}]},
             "then":{"action":"EXCLUDE","value":0.5}}
            """;

    private static final String JSON_UNKNOWN_SOURCE = """
            {"when":{"all":[{"field":"user.is_new","op":"EQ","value":true}]},
             "then":{"action":"DISABLE_SOURCE","value":["TAROT"]}}
            """;

    private static final String JSON_SOURCES_NOT_ARRAY = """
            {"when":{"all":[{"field":"user.is_new","op":"EQ","value":true}]},
             "then":{"action":"DISABLE_SOURCE","value":"VISUAL"}}
            """;

    private static final String JSON_FRACTIONAL_CAP = """
            {"when":{"all":[{"field":"product.available","op":"EQ","value":true}]},
             "then":{"action":"CAP_PER_CATEGORY","value":2.5}}
            """;

    private static final String JSON_BOOST_NO_VALUE = """
            {"when":{"all":[{"field":"product.available","op":"EQ","value":true}]},
             "then":{"action":"BOOST"}}
            """;

    @Test
    @DisplayName("Malformed JSON is reported, not thrown")
    void malformedJsonIsReported() {
        PolicyDefinitionCodec.ParseResult result = codec.read("{ \"when\": ");

        assertFalse(result.ok());
        assertTrue(result.hasCode("definition.malformed"), result.codes().toString());
    }

    @Test
    @DisplayName("Null and blank input are reported, not thrown")
    void nullAndBlankAreReported() {
        assertTrue(codec.read(null).hasCode("definition.malformed"));
        assertTrue(codec.read("   ").hasCode("definition.malformed"));
    }

    @Test
    @DisplayName("Every violation names the part of the definition it came from")
    void violationsCarryAPath() {
        PolicyDefinitionCodec.ParseResult result = codec.read("""
                {
                  "when": { "all": [
                    { "field": "product.nope", "op": "EQ", "value": 1 } ] },
                  "then": { "action": "EXCLUDE" }
                }
                """);

        assertFalse(result.violations().isEmpty());
        assertTrue(result.violations().stream()
                        .allMatch(violation -> violation.path() != null
                                && !violation.path().isBlank()),
                "every violation needs a path an administrator can act on");
    }
}
