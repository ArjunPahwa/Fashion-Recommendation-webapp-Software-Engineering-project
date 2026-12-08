package com.example.softwareproject.orchestration;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BprCandidateRepository
        extends JpaRepository<BprCandidate, BprCandidate.Key> {

    List<BprCandidate> findByCustomerIdOrderBySourceRankAsc(UUID customerId, Limit limit);
}
