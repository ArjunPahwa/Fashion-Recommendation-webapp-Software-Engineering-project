package com.example.softwareproject.customer;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * What a signed-in customer does, and its effect on their profile.
 *
 * Every interaction recomputes the profile. Proposal section 5.4 calls for
 * incremental profile updates; recomputing from the whole history on each
 * interaction is the same result arrived at more simply, and at these volumes
 * — tens of interactions per customer — the cost is a few hundred multiply-adds.
 *
 * Stories S-08, S-09 and S-28.
 */
@Service
public class CustomerActivityService {

    /** Records an interaction and recomputes the customer's profile. */
    public void record(UUID customerId, String productId, InteractionKind kind) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    /** The products currently wishlisted, most recently added first. */
    public List<String> wishlist(UUID customerId) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    /**
     * Removes a product from the wishlist.
     *
     * Deletes the WISHLIST interactions rather than recording a removal
     * event, so the product stops contributing to the profile. That is the
     * intended meaning of removing it.
     */
    public void removeFromWishlist(UUID customerId, String productId) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public PreferencesResponse preferences(UUID customerId) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    public PreferencesResponse setPreferences(UUID customerId, PreferencesRequest request) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
