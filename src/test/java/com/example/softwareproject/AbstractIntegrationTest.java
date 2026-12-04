package com.example.softwareproject;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base class for every test that needs the application context and a real
 * PostgreSQL database.
 *
 * The container is started once per JVM from a static initialiser and is
 * never stopped; Testcontainers' Ryuk sidecar removes it when the JVM exits.
 *
 * It is deliberately NOT managed by @Testcontainers and @Container. Those give
 * a per-class lifecycle: JUnit starts a container before each test class and
 * stops it afterwards. Spring, meanwhile, caches one application context
 * across test classes, so the cached datasource keeps pointing at the first
 * container's port after that container has been stopped — every later class
 * then fails with "Connection to localhost:PORT refused" after a 30-second
 * Hikari timeout.
 *
 * One container plus one cached context is also much faster: the suite starts
 * a single PostgreSQL instance instead of one per test class.
 *
 * MockMvc is configured here because Spring Boot 4 no longer provides it from
 * @SpringBootTest alone. Tests that do not use MockMvc are unaffected.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

    @ServiceConnection
    protected static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }
}
