package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.ProductResponse;
import com.example.softwareproject.security.AuthenticatedCustomer;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The products a new customer is shown to pick from.
 *
 * Deliberately spread across product groups rather than taken from the most
 * popular. Popular products cluster, so a profile built from them would point
 * every new customer at roughly the same region of the embedding space, and
 * the visual source would recommend much the same thing to everyone.
 *
 * Story S-28.
 */
@RestController
@RequestMapping("/api/onboarding")
public class OnboardingController {

    private final OnboardingSampler sampler;

    OnboardingController(OnboardingSampler sampler) {
        this.sampler = sampler;
    }

    @GetMapping("/products")
    public List<ProductResponse> products(@AuthenticationPrincipal AuthenticatedCustomer customer) {
        return sampler.sample(customer.id());
    }
}
