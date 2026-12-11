package com.example.softwareproject.catalog;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Browsing the catalogue. Any signed-in user; the security configuration
 * already requires authentication for everything under /api/**.
 *
 * Story S-06.
 */
@RestController
@RequestMapping("/api/products")
public class CatalogController {

    /**
     * A page cannot be larger than this however large a size the caller asks
     * for. Without a cap, one request could ask for all 4,982 products and
     * their free text in a single response.
     */
    static final int MAX_PAGE_SIZE = 100;
    static final int DEFAULT_PAGE_SIZE = 20;

    private final ProductRepository repository;

    CatalogController(ProductRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public Page<ProductResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size,
            @RequestParam(required = false) String productGroup,
            @RequestParam(required = false) String indexGroup) {

        // Ordered by id, always. A listing with no total order would return
        // rows in whatever order PostgreSQL found them, so paging through the
        // catalogue could show one product twice and miss another.
        Pageable pageable = PageRequest.of(
                Math.max(page, 0),
                Math.clamp(size, 1, MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.ASC, "id"));

        // indexGroup is a plain filter the customer chooses (increment 9). It
        // is not policy evaluation: the Menswear policy's effect is seen in
        // recommendations, where the engine runs.
        boolean byGroup = productGroup != null && !productGroup.isBlank();
        boolean byIndex = indexGroup != null && !indexGroup.isBlank();
        Page<Product> products = byGroup && byIndex
                ? repository.findByProductGroupAndIndexGroup(productGroup, indexGroup, pageable)
                : byGroup ? repository.findByProductGroup(productGroup, pageable)
                : byIndex ? repository.findByIndexGroup(indexGroup, pageable)
                : repository.findAll(pageable);

        return products.map(ProductResponse::from);
    }

    @GetMapping("/{id}")
    public ProductDetailResponse get(@PathVariable String id) {
        return repository.findById(id)
                .map(ProductDetailResponse::from)
                .orElseThrow(() -> new ProductNotFoundException(id));
    }
}
