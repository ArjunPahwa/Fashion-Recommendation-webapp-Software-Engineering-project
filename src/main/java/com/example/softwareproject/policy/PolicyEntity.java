package com.example.softwareproject.policy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * The stored form of a policy.
 *
 * Separate from the Policy record on purpose. Policy is the engine's input and
 * has no Spring or JPA annotations, so the engine stays unit-testable without
 * an application context (CLAUDE.md section 2); this class is the database's
 * view of the same thing, and PolicyStore translates between them.
 *
 * The definition is held as a String rather than as a PolicyDefinition. An
 * AttributeConverter could map the object automatically, but a converter can
 * only return a value or throw, and policy-engine.md requires that a policy
 * with an unreadable definition is *skipped* with an error recorded, never
 * fatal and never partially applied. A throw inside the mapping layer would
 * fail the whole load. Keeping the column as text and parsing explicitly in
 * PolicyStore puts that decision where it can be made.
 */
@Entity
@Table(name = "policy")
public class PolicyEntity {

    @Id
    private String id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Policy.Scope scope;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Policy.Type type;

    @Column(nullable = false)
    private int priority;

    /** New policies are inert until an administrator enables them. */
    @Column(nullable = false)
    private boolean enabled;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String definition;

    /** Optimistic locking: two edits from the same version, second rejected. */
    @Version
    @Column(nullable = false)
    private int version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PolicyEntity() {
    }

    PolicyEntity(String id, String name, Policy.Scope scope, Policy.Type type,
                 int priority, boolean enabled, String definition) {
        this.id = id;
        this.name = name;
        this.scope = scope;
        this.type = type;
        this.priority = priority;
        this.enabled = enabled;
        this.definition = definition;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Policy.Scope getScope() {
        return scope;
    }

    public Policy.Type getType() {
        return type;
    }

    public int getPriority() {
        return priority;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public String getDefinition() {
        return definition;
    }

    public int getVersion() {
        return version;
    }

    public void setName(String name) {
        this.name = name;
        touch();
    }

    public void setPriority(int priority) {
        this.priority = priority;
        touch();
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        touch();
    }

    public void setDefinition(String definition) {
        this.definition = definition;
        touch();
    }

    private void touch() {
        this.updatedAt = Instant.now();
    }
}
