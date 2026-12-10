package com.example.softwareproject.explanation;

/** Model output that is not the structure the prompt asked for. */
public class MalformedOutputException extends Exception {

    public MalformedOutputException(String message) {
        super(message);
    }

    public MalformedOutputException(String message, Throwable cause) {
        super(message, cause);
    }
}
