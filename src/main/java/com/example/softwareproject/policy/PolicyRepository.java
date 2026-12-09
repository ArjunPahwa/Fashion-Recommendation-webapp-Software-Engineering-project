package com.example.softwareproject.policy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PolicyRepository extends JpaRepository<PolicyEntity, String> {

    List<PolicyEntity> findByEnabledTrue();
}
