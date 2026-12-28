package com.canhlabs.funnyapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Cluster-wide lease of one scheduled job (ADR-0050). Written only through the native statements. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "job_lock")
public class JobLock {
    @Id
    @Column(name = "name", length = 64)
    private String name;

    @Column(name = "locked_by", nullable = false, length = 128)
    private String lockedBy;

    @Column(name = "locked_until", nullable = false)
    private Instant lockedUntil;

    /** Last cron slot taken; null when only manual runs have happened. */
    @Column(name = "last_fire_at")
    private Instant lastFireAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
