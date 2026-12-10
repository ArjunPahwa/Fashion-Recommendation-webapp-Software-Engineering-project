package com.example.softwareproject.explanation;

import com.example.softwareproject.security.AuthenticatedCustomer;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Explanations for the products a customer was recommended
 * (explanation-validator.md section 11.1).
 *
 * The customer is taken from the token. The products are the caller's, which
 * is safe because evidence only ever describes the caller's own purchases,
 * and bounded by the same limit as the recommendation endpoint.
 */
@RestController
@RequestMapping("/api/recommendations/explanations")
public class ExplanationController {

    static final int MAX_PRODUCTS = 50;

    private final ExplanationService explanations;

    ExplanationController(ExplanationService explanations) {
        this.explanations = explanations;
    }

    @GetMapping
    public ExplanationsResponse explanations(
            @AuthenticationPrincipal AuthenticatedCustomer customer,
            @RequestParam(defaultValue = "") @NotEmpty @Size(max = MAX_PRODUCTS) List<String> products) {
        return explanations.fetch(customer.id(), products)
                .map(ExplanationsResponse::from)
                .orElseGet(ExplanationsResponse::pending);
    }
}
