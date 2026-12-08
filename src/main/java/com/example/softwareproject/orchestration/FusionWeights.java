package com.example.softwareproject.orchestration;

import com.example.softwareproject.policy.Candidate;

import java.util.Map;

/**
 * The parameters of reciprocal rank fusion, from orchestrator.md section 3.3.
 *
 * k damps the dominance of rank 1: without it the top hit of any source would
 * contribute 1.0 and everything below it far less. 60 is the conventional
 * value from the literature and is kept rather than tuned, because tuning it
 * needs held-out relevance data this project does not have.
 *
 * All weights default to 1.0. Weighting a source higher is a claim that it is
 * more trustworthy, and there is no evidence here to support such a claim;
 * the parameter exists so the claim can be made and measured later.
 */
public record FusionWeights(Map<Candidate.Source, Double> sourceWeights, double k) {

    public static final double DEFAULT_K = 60.0;

    public static FusionWeights defaults() {
        return new FusionWeights(Map.of(
                Candidate.Source.VISUAL, 1.0,
                Candidate.Source.BPR, 1.0,
                Candidate.Source.CATEGORY, 1.0,
                Candidate.Source.POPULARITY, 1.0), DEFAULT_K);
    }

    public double weightFor(Candidate.Source source) {
        Double weight = sourceWeights.get(source);
        if (weight == null) {
            throw new IllegalStateException("No fusion weight configured for " + source);
        }
        return weight;
    }
}
