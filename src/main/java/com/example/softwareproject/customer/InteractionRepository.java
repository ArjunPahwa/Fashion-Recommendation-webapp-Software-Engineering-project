package com.example.softwareproject.customer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface InteractionRepository extends JpaRepository<Interaction, Long> {

    List<Interaction> findByCustomerId(UUID customerId);

    List<Interaction> findByCustomerIdAndKindOrderByOccurredAtDesc(
            UUID customerId, InteractionKind kind);

    long deleteByCustomerIdAndProductIdAndKind(
            UUID customerId, String productId, InteractionKind kind);
}
