package com.example.softwareproject.policy;

import java.util.List;

/**
 * A retrieved product with its provenance and its comparable base score.
 *
 * The base score has already been fused across sources and rescaled to [0,1]
 * by the orchestrator, so it is on the same scale as policy adjustments.
 */
public record Candidate(
        String productId,
        Product product,
        List<SourceHit> provenance,
        double baseScore) {

    /**
     * Product attributes as the engine sees them.
     *
     * The String attributes are nullable on purpose: the source metadata has
     * gaps, and a condition on a null attribute must evaluate false rather
     * than throw.
     */
    public record Product(
            String productType,
            String productGroup,
            String colourGroup,
            String department,
            String indexGroup,
            boolean available,
            boolean purchasedByUser,
            boolean inWishlist) {

        /** A product whose index group is not known. */
        public Product(String productType, String productGroup, String colourGroup,
                       String department, boolean available, boolean purchasedByUser,
                       boolean inWishlist) {
            this(productType, productGroup, colourGroup, department, null,
                    available, purchasedByUser, inWishlist);
        }
    }

    public record SourceHit(Source source, int rank, double rawScore) {
    }

    public enum Source {
        VISUAL, BPR, CATEGORY, POPULARITY
    }

    /** The best (numerically lowest) rank across provenance. */
    public int bestRank() {
        return provenance.stream()
                .mapToInt(SourceHit::rank)
                .min()
                .orElse(Integer.MAX_VALUE);
    }
}
