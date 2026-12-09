package com.example.softwareproject.orchestration;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BprCandidateRepository
        extends JpaRepository<BprCandidate, BprCandidate.Key> {

    /**
     * Pageable rather than Spring Data's Limit: both express "the first n",
     * and this one has been in the API far longer, which matters more than
     * elegance on a framework version this project has already been caught
     * out by twice.
     */
    List<BprCandidate> findByCustomerIdOrderBySourceRankAsc(UUID customerId, Pageable pageable);

    void deleteByCustomerIdIn(List<UUID> customerIds);
}
