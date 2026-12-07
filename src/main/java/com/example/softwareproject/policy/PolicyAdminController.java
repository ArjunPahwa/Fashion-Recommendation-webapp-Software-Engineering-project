package com.example.softwareproject.policy;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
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
 *
 * The controller holds no rules of its own. It translates HTTP to a
 * PolicyCommand and an outcome back to a status code, and every decision about
 * whether a policy is acceptable belongs to PolicyStore, the codec and the
 * validator. A rule enforced here as well would be a second place to keep in
 * step with the specification.
 */
@RestController
@RequestMapping("/api/admin/policies")
public class PolicyAdminController {

    private final PolicyStore store;

    PolicyAdminController(PolicyStore store) {
        this.store = store;
    }

    @GetMapping
    public List<PolicyResponse> list() {
        return store.listAll().stream().map(PolicyResponse::from).toList();
    }

    @GetMapping("/{id}")
    public PolicyResponse get(@PathVariable String id) {
        return PolicyResponse.from(store.findOne(id));
    }

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody PolicyCreateRequest request) {
        PolicyStore.SaveOutcome outcome = store.create(new PolicyStore.PolicyCommand(
                request.id(), request.name(), request.scope(), request.type(),
                request.priority(), request.enabled(), request.definition()));

        return outcome.ok()
                ? ResponseEntity.status(HttpStatus.CREATED)
                        .body(PolicyResponse.from(outcome.stored()))
                : rejected(outcome);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(
            @PathVariable String id, @Valid @RequestBody PolicyUpdateRequest request) {

        PolicyStore.SaveOutcome outcome = store.update(new PolicyStore.PolicyCommand(
                id, request.name(), request.scope(), request.type(),
                request.priority(), request.enabled(), request.definition()),
                request.version());

        return outcome.ok()
                ? ResponseEntity.ok(PolicyResponse.from(outcome.stored()))
                : rejected(outcome);
    }

    /**
     * 400 with every violation, in a body of its own rather than the shared
     * ApiError. ApiError carries its details as a Map keyed by field, and two
     * violations can share a path — a condition that is wrong in two ways —
     * so a map would silently drop one. An administrator fixing a policy needs
     * the whole list.
     */
    private static ResponseEntity<PolicyRejection> rejected(PolicyStore.SaveOutcome outcome) {
        return ResponseEntity.badRequest().body(new PolicyRejection(
                "policy_rejected",
                outcome.violations().stream()
                        .map(PolicyResponse.ViolationResponse::from)
                        .toList()));
    }

    /** Why a submitted policy was refused. */
    public record PolicyRejection(
            String error, List<PolicyResponse.ViolationResponse> violations) {
    }
}
