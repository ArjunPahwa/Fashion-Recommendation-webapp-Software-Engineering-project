package com.example.softwareproject.explanation;

/** Where attempt metrics go. */
@FunctionalInterface
public interface AttemptRecorder {

    void record(AttemptRecord attempt);
}
