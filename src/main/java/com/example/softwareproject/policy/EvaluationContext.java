package com.example.softwareproject.policy;

/** Facts about the customer and the request, fixed for one evaluation. */
public record EvaluationContext(User user, Request request) {

    /**
     * The first four are derived from what the customer did. The last two are
     * what they said about themselves during onboarding, and are null for
     * anyone who skipped it or was imported from the dataset.
     */
    public record User(
            int interactionCount,
            Integer daysSinceLastPurchase,
            String topProductGroup,
            boolean isNew,
            String preferredColour,
            String preferredProductGroup,
            String shoppingFor,
            Integer age) {

        /** A customer who has stated no preferences. */
        public User(int interactionCount, Integer daysSinceLastPurchase,
                    String topProductGroup, boolean isNew) {
            this(interactionCount, daysSinceLastPurchase, topProductGroup, isNew, null, null);
        }

        /** A customer who has not said what they shop for, or their age. */
        public User(int interactionCount, Integer daysSinceLastPurchase,
                    String topProductGroup, boolean isNew,
                    String preferredColour, String preferredProductGroup) {
            this(interactionCount, daysSinceLastPurchase, topProductGroup, isNew,
                    preferredColour, preferredProductGroup, null, null);
        }
    }

    public record Request(Season season, RequestType requestType) {
    }

    public enum Season {
        SPRING, SUMMER, AUTUMN, WINTER
    }

    public enum RequestType {
        HOMEPAGE, SIMILAR_ITEM, WISHLIST
    }
}
