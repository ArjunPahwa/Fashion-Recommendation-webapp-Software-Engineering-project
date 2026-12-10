package com.example.softwareproject.common;

/**
 * Another import of the same type holds the import lock (defect 36). Refused
 * at once with 409 rather than waiting behind it. Not an IllegalStateException,
 * which the catalogue endpoint translates into a failed import.
 */
public class ImportAlreadyRunningException extends RuntimeException {

    public ImportAlreadyRunningException(String importType) {
        super("an import is already running: " + importType);
    }
}
