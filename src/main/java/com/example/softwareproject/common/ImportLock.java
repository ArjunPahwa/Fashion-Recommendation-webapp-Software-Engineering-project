package com.example.softwareproject.common;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * One import of each type at a time (defect 36, the author's decision).
 *
 * A transaction-scoped PostgreSQL advisory lock, keyed on the import type,
 * taken with the non-blocking form at the start of the import transaction. A
 * second import refuses at once with ImportAlreadyRunningException (409)
 * rather than queueing behind the first. The lock is released when the
 * transaction ends, however it ends.
 *
 * For the customer import that is the history phase only. Its profile phase
 * runs afterwards in one transaction per customer, unguarded, so a second
 * import may start while the first is still writing profiles. That is
 * harmless, because each of those writes is a rebuild from committed history
 * under the customer lock, but nothing should rely on this lock for it.
 *
 * The guard is in the operation, not only in the scheduler: the HTTP import
 * calls the importer directly, outside the one-active-run index, which stays
 * as well. It also ends the second reliance on the demonstration account's
 * row update to keep two imports apart, by accident (defects 31 and 36).
 */
public final class ImportLock {

    private ImportLock() {
    }

    /** Must be called inside the import's transaction, which holds the lock until it ends. */
    public static void acquireOrRefuse(JdbcTemplate jdbc, String importType) {
        Boolean acquired = jdbc.queryForObject(
                "SELECT pg_try_advisory_xact_lock(hashtext(?))", Boolean.class, importType);
        if (!Boolean.TRUE.equals(acquired)) {
            throw new ImportAlreadyRunningException(importType);
        }
    }
}
