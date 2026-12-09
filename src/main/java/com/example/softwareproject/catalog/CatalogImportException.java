package com.example.softwareproject.catalog;

/**
 * The catalogue fixtures are missing or inconsistent.
 *
 * Its message names the file involved. That is safe to return: the import
 * endpoint is administrator-only, and an operator told only "import failed"
 * has nowhere to go next.
 */
public class CatalogImportException extends RuntimeException {

    public CatalogImportException(String message, Throwable cause) {
        super(message, cause);
    }
}
