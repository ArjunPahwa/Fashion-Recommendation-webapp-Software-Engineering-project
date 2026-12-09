package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductResponse;
import com.example.softwareproject.security.AuthenticatedCustomer;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The signed-in customer acting on their own account.
 *
 * Every method takes the customer from the verified token, never from the
 * request. There is no path or body parameter naming a customer anywhere
 * here, so one customer cannot act on another's data by changing an id.
 */
@RestController
@RequestMapping("/api/me")
public class MeController {

    private final CustomerActivityService activity;
    private final CatalogQueries catalogue;

    MeController(CustomerActivityService activity, CatalogQueries catalogue) {
        this.activity = activity;
        this.catalogue = catalogue;
    }

    @GetMapping("/preferences")
    public PreferencesResponse preferences(
            @AuthenticationPrincipal AuthenticatedCustomer customer) {
        return activity.preferences(customer.id());
    }

    @PutMapping("/preferences")
    public PreferencesResponse setPreferences(
            @AuthenticationPrincipal AuthenticatedCustomer customer,
            @Valid @RequestBody PreferencesRequest request) {
        return activity.setPreferences(customer.id(), request);
    }

    @PostMapping("/interactions")
    public ResponseEntity<Void> record(
            @AuthenticationPrincipal AuthenticatedCustomer customer,
            @Valid @RequestBody InteractionRequest request) {
        activity.record(customer.id(), request.productId(), request.kind());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @GetMapping("/wishlist")
    public List<ProductResponse> wishlist(
            @AuthenticationPrincipal AuthenticatedCustomer customer) {
        return catalogue.byIds(activity.wishlist(customer.id()));
    }

    @DeleteMapping("/wishlist/{productId}")
    public ResponseEntity<Void> removeFromWishlist(
            @AuthenticationPrincipal AuthenticatedCustomer customer,
            @PathVariable String productId) {
        activity.removeFromWishlist(customer.id(), productId);
        return ResponseEntity.noContent().build();
    }
}
