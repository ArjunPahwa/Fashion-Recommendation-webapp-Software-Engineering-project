package com.example.softwareproject.policy;

public class DuplicatePolicyException extends RuntimeException {

    public DuplicatePolicyException(String policyId) {
        super("A policy with id " + policyId + " already exists");
    }
}
