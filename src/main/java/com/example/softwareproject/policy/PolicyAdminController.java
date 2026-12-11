package com.example.softwareproject.policy;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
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
    public PolicyDetailResponse get(@PathVariable String id) {
        return PolicyDetailResponse.from(store.findOne(id));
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
     * Turning a policy on or off, without touching anything else about it.
     *
     * Not a PUT: the list the administrator is looking at carries no
     * definition, so it has nothing to put. Story S-29.
     */
    @PatchMapping("/{id}/enabled")
    public PolicyResponse setEnabled(
            @PathVariable String id, @Valid @RequestBody PolicyEnabledRequest request) {

        return PolicyResponse.from(
                store.setEnabled(id, request.enabled(), request.version()));
    }

    /** 400 with every violation; see PolicyRejection for why it is its own body. */
    private static ResponseEntity<PolicyRejection> rejected(PolicyStore.SaveOutcome outcome) {
        return ResponseEntity.badRequest().body(new PolicyRejection(
                "policy_rejected",
                outcome.violations().stream()
                        .map(PolicyResponse.ViolationResponse::from)
                        .toList()));
    }
}
