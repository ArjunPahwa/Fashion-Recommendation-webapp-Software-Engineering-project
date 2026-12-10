package com.example.softwareproject.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CLAUDE.md section 2b, checked rather than remembered: a response record
 * holds only JDK types, enums, and other response records (named *Response).
 *
 * Enums are allowed by the author's decision: their constants are the API's
 * vocabulary (a job's status is a state of the state machine), and renaming
 * one is a visible change rather than a silent one. A record is not allowed:
 * its fields are another type's shape, and changing them changes the API
 * without anyone touching a response.
 *
 * Written after defect 23. The rule was written when an importer's
 * ImportSummary was found serialised to HTTP, and that one case was fixed; the
 * same shape remained in RecommendationResponse and the explanation
 * responses, which published policy-engine and explanation types directly. A
 * rule applied to the case that prompted it and not to the rest is what this
 * test is for. No Spring context: it reads the compiled classes.
 */
class ResponseTypesTest {

    private static final Path CLASSES = Path.of("target", "classes");
    private static final String BASE = "com.example.softwareproject";

    @Test
    @DisplayName("Response records expose only JDK and response types (defect 23)")
    void responsesHoldOnlyResponseTypes() throws Exception {
        List<Class<?>> responses = responseRecords();
        assertTrue(responses.size() >= 10, "found only " + responses);

        List<String> leaks = new ArrayList<>();
        for (Class<?> response : responses) {
            for (RecordComponent component : response.getRecordComponents()) {
                collectLeaks(component.getGenericType(), response.getSimpleName() + "." + component.getName(), leaks);
            }
        }
        assertEquals(List.of(), leaks,
                "a response must not publish another type's shape as the API (CLAUDE.md section 2b)");
    }

    private static void collectLeaks(Type type, String where, List<String> leaks) {
        if (type instanceof ParameterizedType parameterized) {
            collectLeaks(parameterized.getRawType(), where, leaks);
            for (Type argument : parameterized.getActualTypeArguments()) {
                collectLeaks(argument, where, leaks);
            }
        } else if (type instanceof GenericArrayType array) {
            collectLeaks(array.getGenericComponentType(), where, leaks);
        } else if (type instanceof Class<?> raw) {
            Class<?> plain = raw.isArray() ? raw.getComponentType() : raw;
            if (!allowed(plain)) {
                leaks.add(where + " is " + plain.getName());
            }
        }
    }

    private static boolean allowed(Class<?> type) {
        if (type.isPrimitive() || type.getName().startsWith("java.")) {
            return true;
        }
        if (type.isRecord() && type.getSimpleName().endsWith("Response")) {
            return true;
        }
        return type.isEnum();
    }

    private static List<Class<?>> responseRecords() throws IOException, ClassNotFoundException {
        List<Class<?>> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(CLASSES)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith("Response.class")).toList()) {
                String name = CLASSES.relativize(file).toString()
                        .replace(java.io.File.separatorChar, '.').replaceAll("\\.class$", "");
                if (name.startsWith(BASE)) {
                    Class<?> type = Class.forName(name);
                    if (type.isRecord()) {
                        found.add(type);
                    }
                }
            }
        }
        return found;
    }
}
