package com.example.softwareproject.customer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    boolean existsByEmailIgnoreCase(String email);

    Optional<Customer> findByEmailIgnoreCase(String email);

    boolean existsByRole(CustomerRole role);

    Optional<Customer> findBySourceCustomerId(String sourceCustomerId);
}
