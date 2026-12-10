package com.example.softwareproject.explanation;

import com.example.softwareproject.catalog.ProductResponse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Builds evidence: section 3, as amended in section 11.4. A port of the
 * research pipeline's build_product_evidence, from pandas to plain Java over
 * rows the caller has already read.
 */
public final class EvidenceBuilder {

    private static final Map<String, Function<ProductResponse, String>> ATTRIBUTE = Map.of(
            "product_type", ProductResponse::productType,
            "colour_group", ProductResponse::colourGroup,
            "product_group", ProductResponse::productGroup,
            "department", ProductResponse::department);

    /**
     * @param recommended the products to explain, in rank order
     * @param purchases   the product of each of the customer's purchases, one
     *                    entry per purchase, so a product bought twice is here twice
     */
    public static List<Evidence> build(List<ProductResponse> recommended, List<ProductResponse> purchases) {
        List<Evidence> evidence = new ArrayList<>(recommended.size());
        for (ProductResponse product : recommended) {
            Map<String, String> attributes = new LinkedHashMap<>();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (String attribute : Evidence.ATTRIBUTES) {
                Function<ProductResponse, String> read = ATTRIBUTE.get(attribute);
                String value = read.apply(product);
                if (value == null) {
                    // Absent, not zero: section 3 distinguishes the two, and
                    // rule 7 then refuses any claim about it.
                    continue;
                }
                attributes.put(attribute, value);
                counts.put(attribute, (int) purchases.stream()
                        .filter(purchase -> Objects.equals(value, read.apply(purchase)))
                        .count());
            }
            evidence.add(new Evidence(product.id(), Map.copyOf(attributes), Map.copyOf(counts)));
        }
        return List.copyOf(evidence);
    }

    private EvidenceBuilder() {
    }
}
