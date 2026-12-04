package com.example.softwareproject.common;

import com.example.softwareproject.customer.DuplicateEmailException;
import com.example.softwareproject.customer.InvalidCredentialsException;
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
