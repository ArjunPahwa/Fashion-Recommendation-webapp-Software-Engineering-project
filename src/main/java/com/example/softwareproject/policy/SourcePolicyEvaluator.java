package com.example.softwareproject.policy;

import java.util.List;
import java.util.Set;

/**
 * Resolves which candidate sources a request will use, from PRE_RETRIEVAL
 * policies.
 *
 * This is where cold start lives. orchestrator.md section 6 requires that the
 * orchestrator contain no branch testing whether a customer is new: a new
 * customer is one whose policies resolved to a smaller source set. The
 * behaviour is therefore configuration, changeable without a deployment,
 * which is the project's central claim demonstrating itself.
 *
 * Plain Java with no Spring, like the other classes in this package that
 * decide anything. Story S-19.
 */
public class SourcePolicyEvaluator {

    /**
     * @param configured the sources the deployment offers
     * @param policies   PRE_RETRIEVAL policies; others are ignored
     */
    public SourceSelection select(Set<Candidate.Source> configured,
                                  List<Policy> policies,
                                  EvaluationContext context) {
        throw new UnsupportedOperationException("not implemented yet");
    }
}
