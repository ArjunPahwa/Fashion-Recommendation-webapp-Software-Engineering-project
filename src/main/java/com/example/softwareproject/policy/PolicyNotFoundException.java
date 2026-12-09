package com.example.softwareproject.policy;

public class PolicyNotFoundException extends RuntimeException {

    public PolicyNotFoundException(String policyId) {
        super("No policy with id " + policyId);
    }
}
