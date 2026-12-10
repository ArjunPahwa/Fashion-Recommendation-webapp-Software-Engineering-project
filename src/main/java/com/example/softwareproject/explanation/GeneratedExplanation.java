package com.example.softwareproject.explanation;

import java.util.List;

/** One explanation as the model returned it, or as the template built it. */
public record GeneratedExplanation(
        String productId,
        int rank,
        String text,
        List<Claim> claims) {
}
