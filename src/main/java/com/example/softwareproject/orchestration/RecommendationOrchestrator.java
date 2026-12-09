package com.example.softwareproject.orchestration;

import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Turns a customer and a limit into a ranked list of products.
 *
 * It resolves which sources to invoke from PRE_RETRIEVAL policies, calls
 * them, fuses their incomparable scores by rank, hands the candidates to the
 * policy engine, and reports what was degraded. It makes no business
 * decisions of its own: which products survive and how they are scored are
 * the policy engine's, per CLAUDE.md section 1.
 *
 * Stories S-19 and S-20.
 */
@Service
public class RecommendationOrchestrator {

    public Recommendations recommend(UUID customerId, int limit) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
