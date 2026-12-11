package com.example.softwareproject.customer;

/**
 * A customer's stated preferences. Any may be null; shopping-for is null
 * only for an imported customer, who never stated one.
 */
public record PreferencesResponse(
        String preferredColour,
        String preferredProductGroup,
        String shoppingFor,
        Integer age) {

    static PreferencesResponse of(Customer customer) {
        return new PreferencesResponse(
                customer.getPreferredColour(), customer.getPreferredProductGroup(),
                customer.getShoppingFor(), customer.getAge());
    }
}
