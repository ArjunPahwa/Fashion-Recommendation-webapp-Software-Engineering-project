package com.example.softwareproject.explanation;

/** One factual claim an explanation makes, declared so it can be checked. */
public record Claim(String attribute, String value, int count) {
}
