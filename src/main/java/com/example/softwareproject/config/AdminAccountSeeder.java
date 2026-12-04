package com.example.softwareproject.config;

import com.example.softwareproject.customer.CustomerAdminFactory;
import com.example.softwareproject.customer.CustomerRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the first administrator from the environment, because registration
 * only ever produces CUSTOMER accounts and there would otherwise be no way to
 * reach an admin endpoint.
 *
 * Deliberately not a migration: a migration would mean committing a password
 * hash to the repository. Deliberately idempotent: it does nothing once any
 * admin exists, so restarting the application cannot resurrect a deleted one
 * or overwrite a changed password.
 */
@Component
public class AdminAccountSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountSeeder.class);

    private final CustomerAdminFactory adminFactory;
    private final String email;
    private final String password;

    public AdminAccountSeeder(
            CustomerAdminFactory adminFactory,
            @Value("${app.admin.email:}") String email,
            @Value("${app.admin.password:}") String password) {
        this.adminFactory = adminFactory;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            log.info("No admin credentials configured; skipping admin seeding");
            return;
        }

        if (adminFactory.adminExists()) {
            log.info("An administrator already exists; skipping admin seeding");
            return;
        }

        adminFactory.createAdmin(email, password);
        log.info("Created the initial administrator account");
    }
}
