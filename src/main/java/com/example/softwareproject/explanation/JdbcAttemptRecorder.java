package com.example.softwareproject.explanation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Writes explanation_attempt rows: the measured record of section 7 of what
 * the validator caught, which the report needs and which no log could give.
 */
@Repository
class JdbcAttemptRecorder implements AttemptRecorder {

    private final JdbcTemplate jdbc;

    JdbcAttemptRecorder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(AttemptRecord attempt) {
        String[] violations = attempt.violations().stream().map(String::valueOf).toArray(String[]::new);
        jdbc.update(con -> {
            var statement = con.prepareStatement("""
                    INSERT INTO explanation_attempt
                        (id, customer_id, product_id, attempt, outcome, violations,
                         latency_ms, model_name, prompt_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """);
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, attempt.customerId());
            statement.setString(3, attempt.productId());
            statement.setInt(4, attempt.attempt());
            statement.setString(5, attempt.outcome().name());
            statement.setArray(6, violations.length == 0 ? null : con.createArrayOf("text", violations));
            statement.setInt(7, (int) Math.min(Integer.MAX_VALUE, attempt.latencyMs()));
            statement.setString(8, attempt.modelName());
            statement.setString(9, attempt.promptVersion());
            return statement;
        });
    }
}
