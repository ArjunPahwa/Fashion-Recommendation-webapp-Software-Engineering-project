package com.example.softwareproject.explanation;

/**
 * A text generator. It supplies text and decides nothing: whether the text is
 * acceptable is the validator's decision (CLAUDE.md section 1).
 */
public interface ExplanationModel {

    String name();

    String generate(String prompt) throws ModelUnavailableException;
}
