package com.example.softwareproject.policy;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Story S-24: policy administration.
 *
 * Sits behind the existing /api/admin/** rule in SecurityConfiguration, so
 * role separation is not re-implemented here.
 */
@RestController
@RequestMapping("/api/admin/policies")
public class PolicyAdminController {

    @GetMapping
    public List<PolicyResponse> list() {
        throw new UnsupportedOperationException("not implemented yet");
    }

    @GetMapping("/{id}")
    public PolicyResponse get(@PathVariable String id) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody PolicyCreateRequest request) {
        throw new UnsupportedOperationException("not implemented yet");
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(
            @PathVariable String id, @Valid @RequestBody PolicyUpdateRequest request) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
