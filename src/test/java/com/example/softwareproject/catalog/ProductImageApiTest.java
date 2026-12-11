package com.example.softwareproject.catalog;

import com.example.softwareproject.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Product images, read from a directory named in configuration.
 *
 * The directory never comes from a request. That is the same rule the catalogue
 * import follows and for the same reason: a path taken from a request is an
 * arbitrary file read, and this endpoint returns raw bytes to anyone signed in.
 *
 * The images themselves are part of a dataset licensed for non-commercial
 * academic use. They are read in place and never copied into the repository.
 */
class ProductImageApiTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "a-sufficiently-long-password";
    private static final Path IMAGES = Path.of("target", "test-images");
    private static final String PRODUCT = "0358753001";

    /** Not a real JPEG, and it does not need to be: the endpoint serves bytes. */
    private static final byte[] PIXELS = "not-really-a-jpeg".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void writeImage() throws IOException {
        // The H&M layout: bucketed by the first three digits of the id.
        Path bucket = IMAGES.resolve(PRODUCT.substring(0, 3));
        Files.createDirectories(bucket);
        Files.write(bucket.resolve(PRODUCT + ".jpg"), PIXELS);
    }

    @Test
    @DisplayName("Asking for an image without a token is unauthorized")
    void imagesRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/products/" + PRODUCT + "/image"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A signed-in customer gets the image bytes")
    void customerGetsTheImage() throws Exception {
        byte[] body = mockMvc.perform(get("/api/products/" + PRODUCT + "/image")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andReturn().getResponse().getContentAsByteArray();

        assertArrayEquals(PIXELS, body);
    }

    @Test
    @DisplayName("A product with no image file is not found, not an error")
    void missingImageIsNotFound() throws Exception {
        // Most of the catalogue has a photograph and some of it does not. A
        // missing one is an ordinary outcome the view renders a placeholder
        // for, so it must not look like a failure.
        mockMvc.perform(get("/api/products/9999999999/image")
                        .header("Authorization", "Bearer " + customerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("An id that is not ten digits is refused before anything is read")
    void malformedIdIsRefused() throws Exception {
        // Refused as not-found rather than bad-request: a different answer for
        // a malformed id than for an absent one tells a prober which shapes
        // reach the filesystem.
        String token = customerToken();

        for (String id : new String[] { "abc", "123", "00000000001", "0358753001x" }) {
            mockMvc.perform(get("/api/products/" + id + "/image")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("A traversal attempt reads nothing outside the configured directory")
    void traversalIsRefused() throws Exception {
        // The ten-digit pattern already makes this unreachable. The test exists
        // because the pattern is one edit away from being relaxed, and the
        // consequence of relaxing it is reading any file the process can see.
        String token = customerToken();

        for (String id : new String[] { "..%2f..%2f..%2fetc%2fpasswd", "....//etc/passwd" }) {
            mockMvc.perform(get("/api/products/" + id + "/image")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().is4xxClientError());
        }
    }

    private String customerToken() throws Exception {
        String email = "image-" + UUID.randomUUID() + "@example.invalid";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","shoppingFor":"Ladieswear"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());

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
}
