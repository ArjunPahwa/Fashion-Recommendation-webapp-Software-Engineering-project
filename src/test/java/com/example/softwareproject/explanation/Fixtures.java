package com.example.softwareproject.explanation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Evidence and model output shared by the explanation tests. */
final class Fixtures {

    static final String TOP = "0000000001";
    static final String OTHER = "0000000002";

    /** Black 53, Garment Upper body 12, Vest top 3, Jersey Basic 0. */
    static Evidence top() {
        return evidence(TOP, "Vest top", "Black", 53, "Garment Upper body", 12, "Jersey Basic", 0, 3);
    }

    static Evidence other() {
        return evidence(OTHER, "Trousers", "Blue", 4, "Garment Lower body", 9, "Denim", 2, 1);
    }

    static Evidence evidence(String id, String type, String colour, int colourCount,
                             String group, int groupCount, String department, int departmentCount,
                             int typeCount) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("product_type", type);
        attributes.put("colour_group", colour);
        attributes.put("product_group", group);
        attributes.put("department", department);
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("product_type", typeCount);
        counts.put("colour_group", colourCount);
        counts.put("product_group", groupCount);
        counts.put("department", departmentCount);
        return new Evidence(id, attributes, counts);
    }

    /** Products 0000000100 onwards, each Black with a distinct count. */
    static List<Evidence> many(int n) {
        return java.util.stream.IntStream.range(0, n)
                .mapToObj(i -> evidence(String.format("%010d", 100 + i), "Vest top", "Black", 10 + i,
                        "Garment Upper body", 1, "Jersey Basic", 1, 1))
                .toList();
    }

    static Map<String, Evidence> byId(Evidence... evidence) {
        return java.util.Arrays.stream(evidence)
                .collect(Collectors.toMap(Evidence::productId, e -> e, (a, b) -> a, LinkedHashMap::new));
    }

    /** A valid one-sentence explanation of the colour count. */
    static String honest(Evidence evidence, int rank) {
        return explanation(evidence.productId(), rank,
                "The customer previously purchased items in " + evidence.attributes().get("colour_group")
                        + " " + evidence.counts().get("colour_group") + " times.",
                claim("colour_group", evidence.attributes().get("colour_group"),
                        evidence.counts().get("colour_group")));
    }

    /** The same, with the count replaced by one the evidence does not support. */
    static String inflated(Evidence evidence, int rank, int claimed) {
        return explanation(evidence.productId(), rank,
                "The customer previously purchased items in " + evidence.attributes().get("colour_group")
                        + " " + claimed + " times.",
                claim("colour_group", evidence.attributes().get("colour_group"), claimed));
    }

    static String explanation(String productId, int rank, String text, String... claims) {
        return """
                {"productId":"%s","rank":%d,"text":"%s","claims":[%s]}"""
                .formatted(productId, rank, text, String.join(",", claims));
    }

    static String claim(String attribute, String value, int count) {
        return """
                {"attribute":"%s","value":"%s","count":%d}""".formatted(attribute, value, count);
    }

    static String response(List<String> explanations) {
        return "{\"explanations\":[" + String.join(",", explanations) + "]}";
    }

    private Fixtures() {
    }
}
