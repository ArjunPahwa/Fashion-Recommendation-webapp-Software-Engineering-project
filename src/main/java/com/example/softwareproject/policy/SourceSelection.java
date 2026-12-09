package com.example.softwareproject.policy;

import java.util.List;
import java.util.Set;

/**
 * Which candidate sources will run, and which policies decided that.
 *
 * The effects are attributed separately from PolicyApplication, which records
 * one policy affecting one *product*. A source decision affects a whole
 * request and has no product, so it is recorded against the workflow run
 * rather than squeezed into a record whose first field would have to be null.
 */
public record SourceSelection(Set<Candidate.Source> sources, List<SourceEffect> effects) {

    /** One PRE_RETRIEVAL policy turning one source on or off. */
    public record SourceEffect(String policyId, Candidate.Source source, boolean enabled) {
    }
}
