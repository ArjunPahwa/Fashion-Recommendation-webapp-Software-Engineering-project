package com.example.softwareproject.customer;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    boolean existsByEmailIgnoreCase(String email);

    Optional<Customer> findByEmailIgnoreCase(String email);

    boolean existsByRole(CustomerRole role);

    Optional<Customer> findBySourceCustomerId(String sourceCustomerId);

    /**
     * Takes the customer row's write lock for the rest of the transaction:
     * the one lock every writer of that customer's profile takes first
     * (defect 26). The customer row, not the profile row, because the
     * customer always exists and the profile may not yet.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> lockById(@Param("id") UUID id);

    /** Every customer id, in the database's order, so reconciliation's order is fixed. */
    @Query(value = "SELECT id FROM customer ORDER BY id", nativeQuery = true)
    List<UUID> findAllIdsInOrder();
}
