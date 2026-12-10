package com.example.softwareproject.catalog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Product photographs, read from a directory named in configuration.
 *
 * The directory never comes from a request. That is the rule the catalogue
 * import already follows, and it matters more here: this endpoint returns raw
 * bytes from the filesystem, so a path taken from a request would be an
 * arbitrary file read for anyone with an account.
 *
 * The images are part of a dataset licensed for non-commercial academic use.
 * They are read in place, wherever they happen to live, and never copied into
 * the repository.
 *
 * Story S-06.
 */
@RestController
@RequestMapping("/api/products")
public class ProductImageController {

    /**
     * An article id and nothing else. This is the whole defence: a value that
     * can only be ten digits cannot name a directory, a parent, or a file
     * anywhere but where it is put below.
     */
    private static final Pattern ARTICLE_ID = Pattern.compile("\\d{10}");

    /** The H&M layout buckets by the first three digits: 035/0358753001.jpg. */
    private static final int BUCKET_LENGTH = 3;

    /**
     * Private, because the bytes are behind authentication and a shared cache
     * must not hold them. Long, because a product's photograph does not change
     * — and a grid of twenty cards would otherwise re-fetch twenty images on
     * every view switch.
     */
    private static final CacheControl CACHE =
            CacheControl.maxAge(Duration.ofDays(7)).cachePrivate();

    /** Null when unconfigured: the application runs without images. */
    private final Path root;

    ProductImageController(@Value("${app.catalog.images:}") String imagesRoot) {
        this.root = imagesRoot == null || imagesRoot.isBlank()
                ? null
                : Path.of(imagesRoot).toAbsolutePath().normalize();
    }

    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable String id) throws IOException {
        // Not-found rather than bad-request for a malformed id. A different
        // answer for a malformed id than for an absent one would tell a prober
        // which shapes of id reach the filesystem at all.
        if (root == null || !ARTICLE_ID.matcher(id).matches()) {
            return ResponseEntity.notFound().build();
        }

        Path file = root
                .resolve(id.substring(0, BUCKET_LENGTH))
                .resolve(id + ".jpg")
                .normalize();

        // Unreachable while the pattern above holds, and kept anyway: the
        // pattern is one edit away from being relaxed for a different id
        // format, and the cost of relaxing it unnoticed is every file this
        // process can open.
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }

        // Most of the catalogue has a photograph and some of it does not. A
        // missing one is an ordinary outcome that the view draws a placeholder
        // for, so it must not look like a failure.
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CACHE)
                .body(Files.readAllBytes(file));
    }
}
