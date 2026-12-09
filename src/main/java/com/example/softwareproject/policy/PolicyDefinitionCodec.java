package com.example.softwareproject.policy;

import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Reads and writes the JSON stored in policy.definition (a jsonb column).
 *
 * Three decisions are worth recording.
 *
 * Reading is a validating parse, not a deserialization. A stored definition
 * comes from an administrator or a hand-edited row, so an unknown field, an
 * unknown operator, a nested condition group or malformed JSON is reported as
 * a PolicyViolation in the same form PolicyValidator uses. read never throws:
 * policy-engine.md requires that an unparseable policy is skipped with a
 * recorded error and never partially applied, which is impossible if the
 * failure arrives as an exception from a mapping layer.
 *
 * This layer is also the only place nesting can be refused at all. A
 * ConditionGroup holds List&lt;Condition&gt;, so a nested group is
 * unrepresentable in Java; the specification's "nested group is rejected" rule
 * has no other home.
 *
 * It checks shape, not sense. "Is this the definition language?" is answered
 * here; "is this a sensible policy?" stays in PolicyValidator. So EXISTS
 * carrying a value parses cleanly and is then rejected by the validator as
 * condition.value.forbidden. One rule, one owner.
 *
 * Writing is done by hand rather than by a mapper. The output shape is fully
 * known and fixed, and writing it explicitly keeps the stored format
 * independent of any annotation or mapper configuration: a field is written by
 * its wire name, so renaming a Java enum constant cannot invalidate stored
 * policies. Operators and actions are written by constant name because there
 * the constant name is the documented wire token; only ConditionField carries
 * a separate dotted form.
 *
 * Part of story S-21.
 */
public class PolicyDefinitionCodec {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Map<String, ConditionField> FIELDS_BY_WIRE_NAME =
            Arrays.stream(ConditionField.values())
                    .collect(Collectors.toUnmodifiableMap(
                            ConditionField::wireName, Function.identity()));

    private static final Set<String> ROOT_KEYS = Set.of("when", "then");
    private static final Set<String> GROUP_KEYS = Set.of("all", "any");
    private static final Set<String> CONDITION_KEYS = Set.of("field", "op", "value");
    private static final Set<String> ACTION_KEYS = Set.of("action", "value");

    // ------------------------------------------------------------------ write

    public String write(PolicyDefinition definition) {
        StringBuilder out = new StringBuilder(256);
        out.append("{\"when\":");
        writeGroup(definition.when(), out);
        out.append(",\"then\":");
        writeAction(definition.then(), out);
        return out.append('}').toString();
    }

    private void writeGroup(ConditionGroup group, StringBuilder out) {
        out.append("{\"")
                .append(group.mode() == ConditionGroup.Mode.ALL ? "all" : "any")
                .append("\":[");
        List<Condition> conditions = group.conditions();
        for (int i = 0; i < conditions.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            writeCondition(conditions.get(i), out);
        }
        out.append("]}");
    }

    private void writeCondition(Condition condition, StringBuilder out) {
        out.append("{\"field\":");
        writeString(condition.field().wireName(), out);
        out.append(",\"op\":");
        writeString(condition.operator().name(), out);
        // An absent value and a null value are the same thing here, so the key
        // is omitted rather than written as null. EXISTS carries no value.
        if (condition.value() != null) {
            out.append(",\"value\":");
            writeValue(condition.value(), out);
        }
        out.append('}');
    }

    /**
     * The value key carries whatever the action takes: a magnitude, an
     * integer cap, or an array of source names. One key rather than three
     * keeps the stored shape as policy-engine.md section 3.4 describes it,
     * and Exclude writes none at all.
     */
    private void writeAction(PolicyAction action, StringBuilder out) {
        out.append("{\"action\":");
        writeString(action.kind().name(), out);
        switch (action) {
            case PolicyAction.Boost boost ->
                    out.append(",\"value\":").append(boost.magnitude());
            case PolicyAction.Penalize penalize ->
                    out.append(",\"value\":").append(penalize.magnitude());
            case PolicyAction.CapPerCategory cap ->
                    out.append(",\"value\":").append(cap.limit());
            case PolicyAction.EnableSource enable ->
                    writeSources(enable.sources(), out);
            case PolicyAction.DisableSource disable ->
                    writeSources(disable.sources(), out);
            case PolicyAction.Exclude ignored -> {
                // Removing a candidate takes no argument.
            }
        }
        out.append('}');
    }

    private void writeSources(List<Candidate.Source> sources, StringBuilder out) {
        out.append(",\"value\":[");
        for (int i = 0; i < sources.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            writeString(sources.get(i).name(), out);
        }
        out.append(']');
    }

    private void writeValue(Object value, StringBuilder out) {
        if (value instanceof String text) {
            writeString(text, out);
        } else if (value instanceof Boolean || value instanceof Number) {
            out.append(value);
        } else if (value instanceof List<?> items) {
            out.append('[');
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) {
                    out.append(',');
                }
                writeValue(items.get(i), out);
            }
            out.append(']');
        } else {
            // The value types are closed by ConditionField.FieldType plus
            // lists of them, so reaching here is a programming error rather
            // than bad input.
            throw new IllegalArgumentException(
                    "unsupported condition value type: " + value.getClass().getName());
        }
    }

    private void writeString(String text, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    // ------------------------------------------------------------------- read

    public ParseResult read(String json) {
        Object root;
        try {
            if (json == null || json.isBlank()) {
                return malformed("the definition is empty");
            }
            root = parse(json);
        } catch (Exception e) {
            // Deliberately Exception and not a Jackson type. The contract is
            // total: read reports and never throws, so every failure mode of
            // the parser has to be caught, and the one parser-dependent line
            // stays confined to parse(..).
            return malformed("the definition is not valid JSON: " + e.getMessage());
        }
        return readParsed(root);
    }

    /**
     * Validates a definition that has already been parsed into plain Map, List
     * and scalar values.
     *
     * This is the entry point the administration API uses. A submitted
     * definition arrives as a Map from the request mapper, and handing that
     * Map straight here keeps every key the administrator sent — a misspelled
     * one included, so the unknown-key rule below can refuse it. Serialising
     * it back to text first and re-parsing would be work that can only lose
     * information.
     */
    public ParseResult readParsed(Object root) {
        List<PolicyViolation> violations = new ArrayList<>();

        if (!(root instanceof Map<?, ?> object)) {
            return malformed("the definition must be a JSON object");
        }

        reportUnknownKeys(object, ROOT_KEYS, "definition", violations);

        Object when = object.get("when");
        Object then = object.get("then");

        if (when == null) {
            violations.add(PolicyViolation.at("when", "definition.whenMissing",
                    "a definition needs a when group"));
        }
        if (then == null) {
            violations.add(PolicyViolation.at("then", "definition.thenMissing",
                    "a definition needs a then action"));
        }

        ConditionGroup group = when == null ? null : readGroup(when, violations);
        PolicyAction action = then == null ? null : readAction(then, violations);

        PolicyDefinition definition = (group == null || action == null)
                ? null
                : new PolicyDefinition(group, action);

        return new ParseResult(definition, List.copyOf(violations));
    }

    /**
     * The only parser-dependent line in this class.
     *
     * Declared throws Exception on purpose. The parser's failure type is not
     * part of this class's contract, and read catches everything anyway, so
     * nothing above this method has to know whether the parser fails with a
     * checked or an unchecked exception.
     */
    private static Object parse(String json) throws Exception {
        return JSON.readValue(json, Object.class);
    }

    private ConditionGroup readGroup(Object raw, List<PolicyViolation> violations) {
        if (!(raw instanceof Map<?, ?> object)) {
            violations.add(PolicyViolation.at("when", "definition.groupMode",
                    "when must be an object holding exactly one of all or any"));
            return null;
        }

        reportUnknownKeys(object, GROUP_KEYS, "when", violations);

        boolean hasAll = object.containsKey("all");
        boolean hasAny = object.containsKey("any");
        if (hasAll == hasAny) {
            violations.add(PolicyViolation.at("when", "definition.groupMode",
                    hasAll
                            ? "when must hold exactly one of all or any, not both"
                            : "when must hold exactly one of all or any"));
            return null;
        }

        String key = hasAll ? "all" : "any";
        ConditionGroup.Mode mode = hasAll ? ConditionGroup.Mode.ALL : ConditionGroup.Mode.ANY;

        if (!(object.get(key) instanceof List<?> entries)) {
            violations.add(PolicyViolation.at("when." + key, "definition.groupNotArray",
                    key + " must be an array of conditions"));
            return null;
        }

        List<Condition> conditions = new ArrayList<>(entries.size());
        boolean usable = true;
        for (int i = 0; i < entries.size(); i++) {
            Condition condition =
                    readCondition(entries.get(i), "when." + key + "[" + i + "]", violations);
            if (condition == null) {
                usable = false;
            } else {
                conditions.add(condition);
            }
        }

        return usable ? new ConditionGroup(mode, List.copyOf(conditions)) : null;
    }

    private Condition readCondition(Object raw, String path, List<PolicyViolation> violations) {
        if (!(raw instanceof Map<?, ?> object)) {
            violations.add(PolicyViolation.at(path, "definition.conditionNotObject",
                    "a condition must be an object"));
            return null;
        }

        // Checked before unknown keys so a nested group is reported as nesting
        // rather than as a stray all or any key.
        if (object.containsKey("all") || object.containsKey("any")) {
            violations.add(PolicyViolation.at(path, "definition.nestedGroup",
                    "condition groups cannot be nested; express this as two policies"));
            return null;
        }

        reportUnknownKeys(object, CONDITION_KEYS, path, violations);

        ConditionField field = readField(object.get("field"), path, violations);
        Condition.Operator operator = readOperator(object.get("op"), path, violations);
        if (field == null || operator == null) {
            return null;
        }
        return new Condition(field, operator, object.get("value"));
    }

    private ConditionField readField(Object raw, String path, List<PolicyViolation> violations) {
        if (!(raw instanceof String wireName)) {
            violations.add(PolicyViolation.at(path + ".field", "definition.fieldMissing",
                    "a condition needs a field name"));
            return null;
        }
        ConditionField field = FIELDS_BY_WIRE_NAME.get(wireName);
        if (field == null) {
            violations.add(PolicyViolation.at(path + ".field", "definition.unknownField",
                    "unknown field " + wireName + "; the field registry is closed"));
        }
        return field;
    }

    private Condition.Operator readOperator(
            Object raw, String path, List<PolicyViolation> violations) {
        if (!(raw instanceof String name)) {
            violations.add(PolicyViolation.at(path + ".op", "definition.operatorMissing",
                    "a condition needs an operator"));
            return null;
        }
        try {
            return Condition.Operator.valueOf(name);
        } catch (IllegalArgumentException e) {
            violations.add(PolicyViolation.at(path + ".op", "definition.unknownOperator",
                    "unknown operator " + name + "; the operator set is closed"));
            return null;
        }
    }

    private PolicyAction readAction(Object raw, List<PolicyViolation> violations) {
        if (!(raw instanceof Map<?, ?> object)) {
            violations.add(PolicyViolation.at("then", "definition.actionNotObject",
                    "then must be an object"));
            return null;
        }

        reportUnknownKeys(object, ACTION_KEYS, "then", violations);

        if (!(object.get("action") instanceof String name)) {
            violations.add(PolicyViolation.at("then.action", "definition.actionMissing",
                    "then needs an action"));
            return null;
        }

        PolicyAction.Kind kind;
        try {
            kind = PolicyAction.Kind.valueOf(name);
        } catch (IllegalArgumentException e) {
            violations.add(PolicyViolation.at("then.action", "definition.unknownAction",
                    "unknown action " + name + "; the action set is closed"));
            return null;
        }

        return readActionValue(kind, object.get("value"), violations);
    }

    /**
     * Builds the action from its value, refusing anything the chosen variant
     * cannot hold.
     *
     * Several of these checks used to live in PolicyValidator. They moved
     * here when PolicyAction became a sealed interface: an Exclude has no
     * field for a magnitude, so "EXCLUDE takes no value" stopped being a rule
     * the validator could break and became a shape it cannot express. JSON
     * can still offer one, which is why the check survives at this boundary
     * and nowhere else.
     */
    private PolicyAction readActionValue(
            PolicyAction.Kind kind, Object value, List<PolicyViolation> violations) {

        switch (kind) {
            case EXCLUDE -> {
                if (value != null) {
                    violations.add(PolicyViolation.at("then.value",
                            "definition.actionValueForbidden",
                            "EXCLUDE removes a candidate outright, so it takes no value"));
                    return null;
                }
                return PolicyAction.exclude();
            }
            case BOOST, PENALIZE -> {
                Double magnitude = number(kind, value, violations);
                if (magnitude == null) {
                    return null;
                }
                return kind == PolicyAction.Kind.BOOST
                        ? PolicyAction.boost(magnitude)
                        : PolicyAction.penalize(magnitude);
            }
            case CAP_PER_CATEGORY -> {
                Double limit = number(kind, value, violations);
                if (limit == null) {
                    return null;
                }
                if (limit != Math.floor(limit)) {
                    violations.add(PolicyViolation.at("then.value",
                            "definition.actionValueType",
                            "CAP_PER_CATEGORY needs a whole number; got " + limit));
                    return null;
                }
                return PolicyAction.capPerCategory(limit.intValue());
            }
            case ENABLE_SOURCE, DISABLE_SOURCE -> {
                List<Candidate.Source> sources = sources(value, violations);
                if (sources == null) {
                    return null;
                }
                return kind == PolicyAction.Kind.ENABLE_SOURCE
                        ? PolicyAction.enableSource(sources)
                        : PolicyAction.disableSource(sources);
            }
        }
        return null;
    }

    private static Double number(
            PolicyAction.Kind kind, Object value, List<PolicyViolation> violations) {
        if (value == null) {
            violations.add(PolicyViolation.at("then.value", "definition.actionValueRequired",
                    kind + " needs a value"));
            return null;
        }
        if (!(value instanceof Number number)) {
            violations.add(PolicyViolation.at("then.value", "definition.actionValueType",
                    kind + " needs a numeric value"));
            return null;
        }
        return number.doubleValue();
    }

    private static List<Candidate.Source> sources(
            Object value, List<PolicyViolation> violations) {
        if (!(value instanceof List<?> entries)) {
            violations.add(PolicyViolation.at("then.value", "definition.actionValueType",
                    "a source action needs an array of source names"));
            return null;
        }
        List<Candidate.Source> sources = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            if (!(entry instanceof String name)) {
                violations.add(PolicyViolation.at("then.value", "definition.actionValueType",
                        "a source name must be a string"));
                return null;
            }
            try {
                sources.add(Candidate.Source.valueOf(name));
            } catch (IllegalArgumentException e) {
                violations.add(PolicyViolation.at("then.value", "definition.unknownSource",
                        "unknown source " + name + "; the source set is closed"));
                return null;
            }
        }
        return sources;
    }

    // ---------------------------------------------------------------- helpers

    /**
     * An unknown key is refused, not ignored. Definitions are hand-authored,
     * so a key spelled "operator" instead of "op" would otherwise produce a
     * rule that silently does nothing, discovered only when a recommendation
     * looks wrong.
     */
    private void reportUnknownKeys(
            Map<?, ?> object, Set<String> allowed, String path,
            List<PolicyViolation> violations) {
        Set<String> unknown = new LinkedHashSet<>();
        for (Object key : object.keySet()) {
            String name = String.valueOf(key);
            if (!allowed.contains(name)) {
                unknown.add(name);
            }
        }
        for (String name : unknown) {
            violations.add(PolicyViolation.at(path + "." + name, "definition.unknownKey",
                    "unknown key " + name + " at " + path + "; expected one of " + allowed));
        }
    }

    private static ParseResult malformed(String message) {
        return new ParseResult(null, List.of(PolicyViolation.at(
                "definition", "definition.malformed", message)));
    }

    /**
     * The outcome of a read: a definition, or the reasons there isn't one.
     * Never both empty.
     */
    public record ParseResult(PolicyDefinition definition, List<PolicyViolation> violations) {

        public boolean ok() {
            return violations.isEmpty();
        }

        public boolean hasCode(String code) {
            return violations.stream().anyMatch(violation -> violation.code().equals(code));
        }

        public List<String> codes() {
            return violations.stream().map(PolicyViolation::code).toList();
        }
    }
}
