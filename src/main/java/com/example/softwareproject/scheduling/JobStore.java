package com.example.softwareproject.scheduling;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence for job definitions and runs.
 *
 * Plain JDBC rather than JPA, for one reason: a second trigger for an active
 * job is detected by its insert failing on the partial unique index, and the
 * scheduler then writes a SKIPPED row. Inside a JPA transaction that first
 * failure would abort the transaction and the second write with it. Each
 * statement here runs on its own unless a method says otherwise.
 */
@Repository
public class JobStore {

    private static final String RUN_COLUMNS = """
            id, job_name, status, attempt, trigger_type, triggered_by, queued_at, started_at,
            finished_at, heartbeat_at, next_attempt_at, reason, message, items_processed
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    JobStore(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------ definitions

    public Optional<JobDefinition> definition(String name) {
        return jdbc.query("SELECT * FROM job_definition WHERE name = ?", DEFINITION, name)
                .stream().findFirst();
    }

    public List<JobDefinition> definitions() {
        return jdbc.query("SELECT * FROM job_definition ORDER BY name", DEFINITION);
    }

    /**
     * Saves a definition edited against the version it carries, and returns
     * it at its new version. An edit against an older version is refused
     * rather than silently overwriting whatever replaced it.
     */
    public JobDefinition updateDefinition(JobDefinition definition) {
        int updated = jdbc.update("""
                UPDATE job_definition
                   SET cron_expression = ?, enabled = ?, depends_on = ?, max_attempts = ?,
                       backoff_seconds = ?, max_duration_ms = ?, version = version + 1
                 WHERE name = ? AND version = ?
                """,
                definition.cronExpression(), definition.enabled(), definition.dependsOn(),
                definition.maxAttempts(), definition.backoffSeconds(), definition.maxDurationMs(),
                definition.name(), definition.version());
        if (updated == 0) {
            int current = definition(definition.name()).map(JobDefinition::version).orElse(-1);
            throw new OptimisticLockingFailureException(
                    "Job " + definition.name() + " was edited at version " + definition.version()
                            + " but is now at version " + current);
        }
        return definition(definition.name()).orElseThrow();
    }

    // ------------------------------------------------------------------- runs

    /** @throws DuplicateKeyException if the job already has an active run */
    public void insertRun(JobRun run) {
        jdbc.update("INSERT INTO job_run (" + RUN_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                run.id(), run.jobName(), run.status().name(), run.attempt(),
                run.triggerType().name(), run.triggeredBy(), ts(run.queuedAt()), ts(run.startedAt()),
                ts(run.finishedAt()), ts(run.heartbeatAt()), ts(run.nextAttemptAt()),
                run.reason(), run.message(), run.itemsProcessed());
    }

    public Optional<JobRun> run(UUID id) {
        return jdbc.query("SELECT " + RUN_COLUMNS + " FROM job_run WHERE id = ?", RUN, id)
                .stream().findFirst();
    }

    /** A job's runs, newest first. */
    public List<JobRun> runs(String jobName) {
        return jdbc.query("SELECT " + RUN_COLUMNS + " FROM job_run WHERE job_name = ? "
                + "ORDER BY queued_at DESC, id", RUN, jobName);
    }

    public Optional<JobRun> latestRun(String jobName) {
        return runs(jobName).stream().findFirst();
    }

    /** Runs in any of the given states, oldest first. */
    public List<JobRun> runsIn(JobStatus... statuses) {
        String[] names = Arrays.stream(statuses).map(Enum::name).toArray(String[]::new);
        return jdbc.query(con -> {
            var statement = con.prepareStatement("SELECT " + RUN_COLUMNS + " FROM job_run "
                    + "WHERE status = ANY (?) ORDER BY queued_at, id");
            statement.setArray(1, con.createArrayOf("text", names));
            return statement;
        }, RUN);
    }

    /**
     * Writes a run's new state, only if the row is still in the state the
     * caller read. False means somebody else moved it first.
     */
    public boolean update(JobRun run, JobStatus expected) {
        return jdbc.update("""
                UPDATE job_run
                   SET status = ?, attempt = ?, started_at = ?, finished_at = ?, heartbeat_at = ?,
                       next_attempt_at = ?, reason = ?, message = ?, items_processed = ?
                 WHERE id = ? AND status = ?
                """,
                run.status().name(), run.attempt(), ts(run.startedAt()), ts(run.finishedAt()),
                ts(run.heartbeatAt()), ts(run.nextAttemptAt()), run.reason(), run.message(),
                run.itemsProcessed(), run.id(), expected.name()) == 1;
    }

    /**
     * Records a success and moves the job's last-succeeded mark in one
     * transaction: the dependency rule reads the mark, and a success that
     * reached one and not the other would unblock or block the wrong runs.
     */
    /**
     * Two guarded moves of one run, committed together or not at all. Defect
     * 20: a failed attempt passes through FAILED or TIMED_OUT, which the
     * one-active-run index does not cover; in one transaction no other
     * connection ever sees the run there.
     */
    public boolean updateTwice(JobRun first, JobStatus expected, JobRun second) {
        Boolean done = transactions.execute(status -> {
            if (!update(first, expected) || !update(second, first.status())) {
                status.setRollbackOnly();
                return false;
            }
            return true;
        });
        return Boolean.TRUE.equals(done);
    }

    public boolean succeed(JobRun run, JobStatus expected) {
        Boolean done = transactions.execute(status -> {
            if (!update(run, expected)) {
                status.setRollbackOnly();
                return false;
            }
            jdbc.update("UPDATE job_definition SET last_succeeded_at = ? WHERE name = ?",
                    ts(run.finishedAt()), run.jobName());
            return true;
        });
        return Boolean.TRUE.equals(done);
    }

    public int heartbeat(UUID runId, Instant at) {
        return jdbc.update("UPDATE job_run SET heartbeat_at = ? WHERE id = ? AND status = 'RUNNING'",
                ts(at), runId);
    }

    // ---------------------------------------------------------------- mapping

    private static final RowMapper<JobDefinition> DEFINITION = (rs, row) -> new JobDefinition(
            rs.getString("name"), rs.getString("cron_expression"), rs.getBoolean("enabled"),
            rs.getString("depends_on"), rs.getInt("max_attempts"), rs.getInt("backoff_seconds"),
            rs.getInt("max_duration_ms"), instant(rs, "last_succeeded_at"), rs.getInt("version"));

    private static final RowMapper<JobRun> RUN = (rs, row) -> new JobRun(
            rs.getObject("id", UUID.class), rs.getString("job_name"),
            JobStatus.valueOf(rs.getString("status")), rs.getInt("attempt"),
            TriggerType.valueOf(rs.getString("trigger_type")), rs.getString("triggered_by"),
            instant(rs, "queued_at"), instant(rs, "started_at"), instant(rs, "finished_at"),
            instant(rs, "heartbeat_at"), instant(rs, "next_attempt_at"),
            rs.getString("reason"), rs.getString("message"),
            (Integer) rs.getObject("items_processed"));

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
