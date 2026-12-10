package com.example.softwareproject;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The application must start from a clean checkout.
 *
 * Written after defect 13, where `@Value("${app.catalog.fixtures}")` named a
 * property that the main configuration did not declare. The application
 * started on the machine it was written on, because that shell happened to
 * export APP_CATALOG_FIXTURES, and failed everywhere else.
 *
 * The whole 269-test suite was green through it. It could not have been
 * otherwise: src/test/resources/application.properties declares what the main
 * file omits, so no test ever resolved the configuration a person runs with.
 * A test that boots the application would not help either, because it would
 * boot it with the test configuration.
 *
 * So this reads the files themselves. It needs no Spring context and no
 * database, and it is the only test in the suite that looks at the
 * configuration a real start would use.
 */
class ConfigurationCompletenessTest {

    private static final Path SOURCES = Path.of("src", "main", "java");
    private static final Path ENV_EXAMPLE = Path.of(".env.example");
    private static final Path CONFIGURATION =
            Path.of("src", "main", "resources", "application.properties");

    /** @Value("${some.key}") and @Value("${some.key:a default}"). */
    private static final Pattern INJECTED =
            Pattern.compile("@Value\\s*\\(\\s*\"\\$\\{([^}\"]+)}\"");

    /** ${ENV_VAR} and ${ENV_VAR:a default}, as used on the right of a property. */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");

    /**
     * The one value that may have no default anywhere.
     *
     * A missing signing key must stop the application rather than fall back to
     * something weak, because a development default is the thing that
     * eventually ships. Everything else either has a default or is declared.
     */
    private static final Set<String> MAY_HAVE_NO_DEFAULT = Set.of("JWT_SECRET");

    @Test
    @DisplayName("Every injected property is declared or carries its own default")
    void everyInjectedPropertyIsSatisfiable() throws IOException {
        Set<String> declared = declaredKeys();
        List<String> unsatisfiable = new ArrayList<>();

        for (String key : injectedKeys()) {
            // A default inside the annotation satisfies it on its own.
            if (key.contains(":")) {
                continue;
            }
            if (!declared.contains(key)) {
                unsatisfiable.add(key);
            }
        }

        assertEquals(List.of(), unsatisfiable,
                "these are injected with @Value but neither declared in "
                        + CONFIGURATION + " nor given a default, so the application "
                        + "will not start without an environment variable nobody "
                        + "has been told about");
    }

    @Test
    @DisplayName("Only the signing key may resolve to nothing")
    void onlyTheSigningKeyMayHaveNoDefault() throws IOException {
        List<String> withoutDefault = new ArrayList<>();

        for (String line : Files.readAllLines(CONFIGURATION, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            Matcher matcher = PLACEHOLDER.matcher(trimmed);
            while (matcher.find()) {
                String placeholder = matcher.group(1);
                if (!placeholder.contains(":")) {
                    withoutDefault.add(placeholder);
                }
            }
        }

        assertEquals(MAY_HAVE_NO_DEFAULT, Set.copyOf(withoutDefault),
                "a property with no default must be a deliberate startup failure, "
                        + "and there is exactly one of those");
    }

    @Test
    @DisplayName("The signing key still has no default")
    void theSigningKeyHasNoDefault() throws IOException {
        // The other direction of the same rule. Satisfying the test above by
        // giving JWT_SECRET a development default would be the worst possible
        // way to make it pass, so that way is closed.
        String file = Files.readString(CONFIGURATION, StandardCharsets.UTF_8);

        assertTrue(file.contains("${JWT_SECRET}"),
                "app.jwt.secret must stay ${JWT_SECRET} with no default: a missing "
                        + "key has to stop the application, not fall back to a weak one");
    }

    @Test
    @DisplayName("Every variable .env.example documents is read by the configuration (defect 24)")
    void documentedVariablesAreRead() throws IOException {
        // Defect 24: DEMO_EMAIL and DEMO_PASSWORD stopped being read when the
        // property lines naming them were removed, and nothing noticed,
        // because an unread variable is simply ignored. The variables people
        // are told to set are the ones in .env.example.
        String configuration = Files.readString(CONFIGURATION, StandardCharsets.UTF_8);
        Pattern documented = Pattern.compile("^#?\\s*([A-Z][A-Z0-9_]+)=");
        Set<String> names = new LinkedHashSet<>();
        for (String line : Files.readAllLines(ENV_EXAMPLE, StandardCharsets.UTF_8)) {
            Matcher matcher = documented.matcher(line.trim());
            if (matcher.find()) {
                names.add(matcher.group(1));
            }
        }

        assertTrue(names.containsAll(Set.of("DEMO_EMAIL", "DEMO_PASSWORD")),
                "the demonstration account's variables must be documented: " + names);
        List<String> unread = names.stream()
                .filter(name -> !configuration.contains("${" + name + "}")
                        && !configuration.contains("${" + name + ":"))
                .toList();
        assertEquals(List.of(), unread, "documented in " + ENV_EXAMPLE + " but read by nothing");
    }

    private Set<String> injectedKeys() throws IOException {
        Set<String> keys = new LinkedHashSet<>();
        try (Stream<Path> sources = Files.walk(SOURCES)) {
            for (Path source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher matcher = INJECTED.matcher(
                        Files.readString(source, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    keys.add(matcher.group(1));
                }
            }
        }
        return keys;
    }

    private Set<String> declaredKeys() throws IOException {
        Set<String> keys = new LinkedHashSet<>();
        for (String line : Files.readAllLines(CONFIGURATION, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) {
                continue;
            }
            keys.add(trimmed.substring(0, trimmed.indexOf('=')).trim());
        }
        return keys;
    }
}
