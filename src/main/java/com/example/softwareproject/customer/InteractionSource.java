package com.example.softwareproject.customer;

/**
 * Where an interaction row came from (migration V8, defect 32). A re-import
 * replaces IMPORTED rows only; LIVE rows are what a customer did in the
 * application, and no import touches them.
 */
public enum InteractionSource {
    IMPORTED,
    LIVE
}
