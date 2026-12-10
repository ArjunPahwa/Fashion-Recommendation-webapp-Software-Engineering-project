package com.example.softwareproject.explanation;

import java.util.ArrayList;
import java.util.List;

/**
 * The deterministic fallback of section 5.1, built by string construction
 * from evidence so that it passes the validator by construction.
 *
 * A zero count is stated in words and carries no claim (section 11.2), so a
 * template never names a numeral that is not a claimed count, and never makes
 * a zero claim that rule 5 would have to judge.
 */
public final class ExplanationTemplate {

    public static GeneratedExplanation from(Evidence evidence, int rank) {
        throw new UnsupportedOperationException("defect 21: placeholder template not yet implemented");
    }

    private ExplanationTemplate() {
    }
}
