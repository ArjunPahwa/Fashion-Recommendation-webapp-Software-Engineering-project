package com.example.softwareproject.explanation;

import java.util.List;
import java.util.Map;

/**
 * The seven rules of explanation-validator.md section 4, with rule 5 as
 * amended in section 11.2.
 */
public final class ExplanationValidator {

    /**
     * @param evidence the recommendation set, keyed by product id
     * @return every rule broken; empty means valid
     */
    public List<Violation> validate(GeneratedExplanation explanation, Map<String, Evidence> evidence) {
        throw new UnsupportedOperationException("not implemented");
    }
}
