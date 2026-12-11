package com.example.softwareproject.catalog;

import com.example.softwareproject.AbstractIntegrationTest;
import com.example.softwareproject.customer.CustomerAdminFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stories S-05 and S-06: browsing the catalogue, and triggering an import.
 *
 * The fixtures directory is `target/test-fixtures` for every test, set in
 * src/test/resources/application.properties rather than per class. A
 * @TestPropertySource here would fork Spring's context cache for the sake of
 * one property, which is what made the suite take four minutes in increment 2.
 */
class CatalogApiTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "a-sufficiently-long-password";
    private static final Path FIXTURES = Path.of("target", "test-fixtures");
    private static final int DIMENSIONS = 768;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CustomerAdminFactory adminFactory;

    @Autowired
    private ProductRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetCatalogue() throws IOException {
        jdbc.update("DELETE FROM product");
        if (Files.exists(FIXTURES)) {
            try (var paths = Files.list(FIXTURES)) {
                for (Path path : paths.toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    // ------------------------------------------------------------- browsing

    @Test
    @DisplayName("Browsing the catalogue without a token is unauthorized")
    void browsingRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A signed-in customer browses a page of products, ordered by id")
    void customerBrowsesCatalogue() throws Exception {
        storeProducts(25);

        mockMvc.perform(get("/api/products?page=0&size=10")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.content[0].id").value("0000000001"))
                .andExpect(jsonPath("$.content[9].id").value("0000000010"));
    }

    @Test
    @DisplayName("Page size is capped so one request cannot ask for the whole catalogue")
    void pageSizeIsCapped() throws Exception {
        storeProducts(25);

        mockMvc.perform(get("/api/products?page=0&size=5000")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(25))
                .andExpect(jsonPath("$.size").value(100));
    }

    @Test
    @DisplayName("The catalogue can be filtered by product group")
    void catalogueFiltersByProductGroup() throws Exception {
        storeProducts(6);
        jdbc.update("UPDATE product SET product_group = 'Shoes' WHERE id IN (?, ?)",
                "0000000002", "0000000004");

        mockMvc.perform(get("/api/products?productGroup=Shoes")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value("0000000002"));
    }

    @Test
    @DisplayName("The catalogue can be filtered by index group, which is what a shopper shops for")
    void catalogueFiltersByIndexGroup() throws Exception {
        // Increment 9, the author's "make it filterable": a plain filter the
        // customer chooses, not policy evaluation. The policy's effect is
        // seen in recommendations.
        storeProducts(6);
        jdbc.update("UPDATE product SET index_group = 'Ladieswear'");
        jdbc.update("UPDATE product SET index_group = 'Menswear' WHERE id IN (?, ?, ?)",
                "0000000003", "0000000005", "0000000006");

        mockMvc.perform(get("/api/products?indexGroup=Menswear")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].id").value("0000000003"))
                .andExpect(jsonPath("$.content[0].indexGroup").value("Menswear"));
    }

    @Test
    @DisplayName("One product comes back with its description")
    void oneProductIsReturned() throws Exception {
        storeProducts(1);

        mockMvc.perform(get("/api/products/0000000001")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("0000000001"))
                .andExpect(jsonPath("$.name").value("Product 1"))
                .andExpect(jsonPath("$.detailDescription").value("Describes product 1."))
                .andExpect(jsonPath("$.purchaseCount").value(1));
    }

    @Test
    @DisplayName("A product that does not exist is not found")
    void unknownProductIsNotFound() throws Exception {
        mockMvc.perform(get("/api/products/0000009999")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isNotFound());
    }

    // --------------------------------------------------------------- import

    @Test
    @DisplayName("A customer cannot trigger an import")
    void customerCannotImport() throws Exception {
        mockMvc.perform(post("/api/admin/catalog/import")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isForbidden());

        assertEquals(0, repository.count());
    }

    @Test
    @DisplayName("An administrator imports the catalogue and gets a summary back")
    void administratorImportsCatalogue() throws Exception {
        writeFixtures();

        mockMvc.perform(post("/api/admin/catalog/import")
                        .header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productsRead").value(2))
                .andExpect(jsonPath("$.productsWritten").value(2))
                .andExpect(jsonPath("$.vectorsLoaded").value(2));

        assertEquals(2, repository.count());
    }

    @Test
    @DisplayName("An import with no fixtures present reports what is missing")
    void missingFixturesAreReported() throws Exception {
        String response = mockMvc.perform(post("/api/admin/catalog/import")
                        .header("Authorization", "Bearer " + adminToken()))
                .andExpect(status().isInternalServerError())
                .andReturn().getResponse().getContentAsString();

        // An empty 500 body would leave an administrator with nowhere to go.
        // The endpoint is admin-only, so naming the file is safe and is the
        // whole point.
        assertTrue(response.contains("products.jsonl"), response);
    }

    // ---------------------------------------------------------------- helpers

    private void storeProducts(int count) {
        for (int number = 1; number <= count; number++) {
            jdbc.update("""
                    INSERT INTO product (id, name, product_type, product_group,
                                         colour_group, department, detail_description,
                                         available, purchase_count)
                    VALUES (?, ?, 'Type', 'Garment Upper body', 'Black', 'Dept', ?, true, ?)
                    """,
                    String.format("%010d", number),
                    "Product " + number,
                    "Describes product " + number + ".",
                    number);
        }
    }

    private void writeFixtures() throws IOException {
        Files.createDirectories(FIXTURES);
        Files.writeString(FIXTURES.resolve("products.jsonl"), """
                {"id":"0000000001","name":"One","product_type":"Vest top",\
                "product_group":"Garment Upper body","colour_group":"Black",\
                "department":"Jersey Basic","detail_description":"First.",\
                "purchase_count":5}
                {"id":"0000000002","name":"Two","product_type":"Shorts",\
                "product_group":"Garment Lower body","colour_group":"Blue",\
                "department":"Denim","detail_description":"Second.",\
                "purchase_count":9}
                """, StandardCharsets.UTF_8);

        ByteBuffer buffer = ByteBuffer.allocate(2 * DIMENSIONS * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < 2; row++) {
            for (int dimension = 0; dimension < DIMENSIONS; dimension++) {
                buffer.putFloat(dimension == 0 ? 1.0f : 0.0f);
            }
        }
        Files.write(FIXTURES.resolve("product_vectors.bin"), buffer.array());
    }

    private String adminToken() throws Exception {
        String email = unique("admin");
        adminFactory.createAdmin(email, PASSWORD);
        return tokenFor(email);
    }

    private String customerToken() throws Exception {
        String email = unique("customer");
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","shoppingFor":"Ladieswear"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
        return tokenFor(email);
    }

    private String tokenFor(String email) throws Exception {
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        int start = response.indexOf("\"token\":\"") + 9;
        return response.substring(start, response.indexOf('"', start));
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }
}
