package com.example.softwareproject.common;

import org.springframework.web.method.annotation.HandlerMethodValidationException;
import com.example.softwareproject.scheduling.JobDefinitionRejectedException;
import com.example.softwareproject.scheduling.JobNotFoundException;
import com.example.softwareproject.customer.DuplicateEmailException;
import com.example.softwareproject.customer.InvalidCredentialsException;
import com.example.softwareproject.catalog.CatalogImportException;
import com.example.softwareproject.catalog.ProductNotFoundException;
import com.example.softwareproject.policy.DuplicatePolicyException;
import com.example.softwareproject.policy.PolicyNotFoundException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(DuplicateEmailException.class)
    ResponseEntity<ApiError> duplicateEmail(DuplicateEmailException exception) {
        return error(HttpStatus.CONFLICT, "duplicate_email", exception.getMessage(), Map.of());
    }

    /**
     * 401 with one fixed message for both an unknown email and a wrong
     * password. The details map stays empty on purpose: anything specific here
     * would tell a caller which accounts exist.
     */
    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<ApiError> invalidCredentials(InvalidCredentialsException exception) {
        return error(HttpStatus.UNAUTHORIZED, "invalid_credentials",
                exception.getMessage(), Map.of());
    }

    @ExceptionHandler(ProductNotFoundException.class)
    ResponseEntity<ApiError> productNotFound(ProductNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "product_not_found", exception.getMessage(), Map.of());
    }

    /**
     * 500, because missing or inconsistent fixtures are a fault on this side
     * rather than anything the caller did. The message names the file, which
     * is the only actionable thing an operator can be given.
     */
    @ExceptionHandler(CatalogImportException.class)
    ResponseEntity<ApiError> catalogImportFailed(CatalogImportException exception) {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "catalog_import_failed",
                exception.getMessage(), Map.of());
    }

    /** Defect 36: another import of the same type holds the import lock. */
    @ExceptionHandler(ImportAlreadyRunningException.class)
    ResponseEntity<ApiError> importAlreadyRunning(ImportAlreadyRunningException exception) {
        return error(HttpStatus.CONFLICT, "import_already_running", "an import is already running", Map.of());
    }

    @ExceptionHandler(DuplicatePolicyException.class)
    ResponseEntity<ApiError> duplicatePolicy(DuplicatePolicyException exception) {
        return error(HttpStatus.CONFLICT, "duplicate_policy", exception.getMessage(), Map.of());
    }

    @ExceptionHandler(PolicyNotFoundException.class)
    ResponseEntity<ApiError> policyNotFound(PolicyNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "policy_not_found", exception.getMessage(), Map.of());
    }

    @ExceptionHandler(JobNotFoundException.class)
    ResponseEntity<ApiError> jobNotFound(JobNotFoundException exception) {
        return error(HttpStatus.NOT_FOUND, "job_not_found", exception.getMessage(), Map.of());
    }

    @ExceptionHandler(JobDefinitionRejectedException.class)
    ResponseEntity<ApiError> jobDefinitionRejected(JobDefinitionRejectedException exception) {
        return error(HttpStatus.BAD_REQUEST, "job_definition_rejected",
                exception.getMessage(), exception.details());
    }

    /**
     * 409 for an edit made against a version that is no longer current.
     *
     * Handled here rather than in the policy package because it is a property
     * of any versioned entity, not of policies. The message names both
     * versions: the administrator needs to know what they were editing and
     * what it has become, or they cannot decide whether to reapply the edit.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ApiError> versionConflict(OptimisticLockingFailureException exception) {
        return error(HttpStatus.CONFLICT, "version_conflict", exception.getMessage(), Map.of());
    }

    /** A constraint on a request parameter, such as the explanation product list. */
    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ApiError> invalidParameters(HandlerMethodValidationException exception) {
        return error(HttpStatus.BAD_REQUEST, "validation_failed",
                "The request contains invalid values", Map.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidRequest(MethodArgumentNotValidException exception) {
        Map<String, String> details = new TreeMap<>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            details.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return error(HttpStatus.BAD_REQUEST, "validation_failed",
                "The request contains invalid values", details);
    }

    private ResponseEntity<ApiError> error(
            HttpStatus status, String code, String message, Map<String, String> details) {
        ApiError body = new ApiError(
                Instant.now(), status.value(), code, message, details);
        return ResponseEntity.status(status).body(body);
    }
}
