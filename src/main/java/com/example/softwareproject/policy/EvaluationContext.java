package com.example.softwareproject.policy;

/** Facts about the customer and the request, fixed for one evaluation. */
public record EvaluationContext(User user, Request request) {

    public record User(
            int interactionCount,
            Integer daysSinceLastPurchase,
            String topProductGroup,
            boolean isNew) {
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
