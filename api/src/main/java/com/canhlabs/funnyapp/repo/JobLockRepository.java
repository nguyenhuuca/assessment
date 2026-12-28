package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.JobLock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Lease statements on {@code job_lock} (spec-distributed-job-lock, ADR-0050). Each method is one statement in its own
 * short transaction, and all time comparisons use the database clock.
 */
public interface JobLockRepository extends JpaRepository<JobLock, String> {

    /** 1 = lock taken. Needs an expired lease and, for a cron run, a slot newer than the last one taken. */
    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO job_lock (name, locked_by, locked_until, last_fire_at, updated_at)
            VALUES (:name, :holder, now() + make_interval(secs => :leaseSeconds), CAST(:fireAt AS timestamptz), now())
            ON CONFLICT (name) DO UPDATE
               SET locked_by    = EXCLUDED.locked_by,
                   locked_until = EXCLUDED.locked_until,
                   last_fire_at = COALESCE(EXCLUDED.last_fire_at, job_lock.last_fire_at),
                   updated_at   = now()
             WHERE job_lock.locked_until < now()
               AND (EXCLUDED.last_fire_at IS NULL
                    OR job_lock.last_fire_at IS NULL
                    OR job_lock.last_fire_at < EXCLUDED.last_fire_at)
            """, nativeQuery = true)
    int acquire(@Param("name") String name, @Param("holder") String holder,
                @Param("leaseSeconds") long leaseSeconds, @Param("fireAt") Instant fireAt);

    /** 1 = still the owner and the lease was extended; 0 = the lease is lost. */
    @Modifying
    @Transactional
    @Query(value = """
            UPDATE job_lock SET locked_until = now() + make_interval(secs => :leaseSeconds), updated_at = now()
             WHERE name = :name AND locked_by = :holder AND locked_until >= now()
            """, nativeQuery = true)
    int renew(@Param("name") String name, @Param("holder") String holder,
              @Param("leaseSeconds") long leaseSeconds);

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE job_lock SET locked_until = now(), updated_at = now() WHERE name = :name AND locked_by = :holder
            """, nativeQuery = true)
    int release(@Param("name") String name, @Param("holder") String holder);

    /** Frees every live lease of one holder (shutdown). */
    @Modifying
    @Transactional
    @Query(value = """
            UPDATE job_lock SET locked_until = now(), updated_at = now()
             WHERE locked_by = :holder AND locked_until > now()
            """, nativeQuery = true)
    int releaseAll(@Param("holder") String holder);

    @Query(value = "SELECT name FROM job_lock WHERE locked_until > now()", nativeQuery = true)
    List<String> findLocked();
}
