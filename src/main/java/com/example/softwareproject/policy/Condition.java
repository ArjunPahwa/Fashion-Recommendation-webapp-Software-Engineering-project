package com.example.softwareproject.policy;

/**
 * One leaf condition. The operator set is closed and the field set is a
 * registry, so a policy is data interpreted by fixed code and never code.
 */
public record Condition(ConditionField field, Operator operator, Object value) {

    public enum Operator {
        EQ, NEQ, IN, NOT_IN, GT, GTE, LT, LTE, EXISTS
    }
}
