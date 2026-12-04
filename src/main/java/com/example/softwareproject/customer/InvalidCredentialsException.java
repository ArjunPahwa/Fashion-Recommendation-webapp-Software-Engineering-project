package com.example.softwareproject.customer;

/**
 * Thrown for both an unknown email and a wrong password, deliberately with one
 * message, so that a caller cannot use the response to learn which accounts
 * exist.
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Email or password is incorrect");
    }
}
