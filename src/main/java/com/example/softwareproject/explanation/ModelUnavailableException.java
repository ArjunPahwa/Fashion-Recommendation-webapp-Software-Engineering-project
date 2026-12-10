package com.example.softwareproject.explanation;

/** The model could not be reached or did not answer in time. */
public class ModelUnavailableException extends Exception {

    public ModelUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
