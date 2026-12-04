package com.example.softwareproject.security;

public class InvalidTokenException extends RuntimeException {

    public InvalidTokenException(Throwable cause) {
        super("The supplied token is not valid", cause);
    }
}
