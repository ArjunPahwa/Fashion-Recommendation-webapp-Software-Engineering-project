package com.example.softwareproject.customer;

import com.example.softwareproject.security.AuthenticatedCustomer;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AuthenticationController {

    private final AuthenticationService authenticationService;

    public AuthenticationController(AuthenticationService authenticationService) {
        this.authenticationService = authenticationService;
    }

    @PostMapping("/auth/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authenticationService.login(request);
    }

    /** Confirms who the bearer token identifies. Used by the client and by the RBAC tests. */
    @GetMapping("/me")
    public AuthenticatedCustomer me(@AuthenticationPrincipal AuthenticatedCustomer customer) {
        return customer;
    }
}
