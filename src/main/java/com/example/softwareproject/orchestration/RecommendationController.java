package com.example.softwareproject.orchestration;

import com.example.softwareproject.explanation.ExplanationRequests;
import com.example.softwareproject.explanation.ExplanationService;
import com.example.softwareproject.catalog.CatalogQueries;
import com.example.softwareproject.catalog.ProductResponse;
import com.example.softwareproject.customer.CustomerRole;
import com.example.softwareproject.security.AuthenticatedCustomer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The recommendation endpoint. Story S-26.
 *
 * It takes no customer id. The signed-in identity comes from the verified
 * token, so there is no parameter for one user to put another user's id in.
 * A field that cannot be sent cannot be forged, which is the same rule
 * CLAUDE.md section 5 applies to the role on registration.
 */
@RestController
@RequestMapping("/api/recommendations")
public class RecommendationController {

    private static final Logger log = LoggerFactory.getLogger(RecommendationController.class);

    /**
     * A caller cannot ask for more than this however large a limit it sends.
     * The orchestrator retrieves {@value RecommendationOrchestrator#POOL_PER_SOURCE}
     * per source, so a larger limit could not be satisfied anyway and would
     * only promise more than the pipeline holds.
     */
    static final int MAX_LIMIT = 50;
    static final int DEFAULT_LIMIT = 20;

    private final RecommendationOrchestrator orchestrator;
    private final CatalogQueries catalogue;
    private final ExplanationService explanations;

    RecommendationController(RecommendationOrchestrator orchestrator, CatalogQueries catalogue,
                             ExplanationService explanations) {
        this.orchestrator = orchestrator;
        this.catalogue = catalogue;
        this.explanations = explanations;
    }

    @GetMapping
    public RecommendationResponse recommend(
            @AuthenticationPrincipal AuthenticatedCustomer customer,
            @RequestParam(defaultValue = "" + DEFAULT_LIMIT) int limit) {

        Recommendations result =
                orchestrator.recommend(customer.id(), Math.clamp(limit, 1, MAX_LIMIT));

        // One query for the whole list rather than one per product, and
        // byIds preserves the order it is given: the ranking is the
        // orchestrator's and the catalogue must not reorder it.
        List<ProductResponse> products = catalogue.byIds(result.products());

        return new RecommendationResponse(
                products,
                result.sourcesUsed(),
                result.sourcesEmpty(),
                result.sourcesFailed(),
                result.degraded(),
                result.reason(),
                // Attribution names the policies behind the ordering, which is
                // the administrator's merchandising strategy. A customer gets
                // the products; only an admin is told why they are in that
                // order.
                customer.role() == CustomerRole.ADMIN
                        ? result.applications().stream().map(PolicyApplicationResponse::from).toList() : null,
                // Same rule: a cap that did nothing must be visible to whoever
                // can change it, and to nobody else.
                customer.role() == CustomerRole.ADMIN
                        ? result.overrides().stream().map(CapOverrideResponse::from).toList() : null,
                // Started here and never waited for: generation takes seconds
                // and this response has a 500 ms budget (CLAUDE.md section 7).
                result.products().isEmpty() ? null : startExplanations(customer, result));
    }

    /**
     * Defect 27: explanations never block a recommendation, and that includes
     * failing to start. The recommendations are already computed, so they are
     * returned without a status; polling the explanations endpoint starts
     * generation again.
     */
    private ExplanationRequests.Status startExplanations(AuthenticatedCustomer customer, Recommendations result) {
        try {
            return explanations.start(customer.id(), result.products());
        } catch (RuntimeException e) {
            log.warn("Explanations could not be started for customer {}; recommendations returned without them",
                    customer.id(), e);
            return null;
        }
    }
}
