package com.example.softwareproject.policy;

import java.util.List;

/**
 * Exactly one of ALL or ANY over a flat list of leaf conditions.
 *
 * Nesting is not permitted. Arbitrary nesting makes rules hard to reason
 * about, hard to preview and hard to test exhaustively; anything needing it
 * can be expressed as two policies.
 */
public record ConditionGroup(Mode mode, List<Condition> conditions) {

    public enum Mode {
        ALL, ANY
    }

    public static ConditionGroup all(Condition... conditions) {
        return new ConditionGroup(Mode.ALL, List.of(conditions));
    }

    public static ConditionGroup any(Condition... conditions) {
        return new ConditionGroup(Mode.ANY, List.of(conditions));
    }
}
