package com.example.softwareproject.explanation;

/**
 * One explanation as the model returned it, or as the template built it, in
 * placeholder form (explanation-validator.md section 12.1): it holds no
 * number and no evidence value until ExplanationRenderer fills them in.
 */
public record GeneratedExplanation(
        String productId,
        int rank,
        String text) {
}
