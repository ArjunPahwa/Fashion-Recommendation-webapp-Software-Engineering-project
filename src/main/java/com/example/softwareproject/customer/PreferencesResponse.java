package com.example.softwareproject.customer;

/** A customer's stated preferences. Either may be null. */
public record PreferencesResponse(String preferredColour, String preferredProductGroup) {

    static PreferencesResponse of(Customer customer) {
        return new PreferencesResponse(
                customer.getPreferredColour(), customer.getPreferredProductGroup());
    }
}
