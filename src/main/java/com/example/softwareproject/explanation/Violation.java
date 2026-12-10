package com.example.softwareproject.explanation;

/**
 * A validation rule an explanation broke: the rule's number from section 4,
 * and what exactly was wrong, worded so it can be put back to the model.
 */
public record Violation(int rule, String detail) {
}
