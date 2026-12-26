package com.canhlabs.funnyapp.repo;

import com.canhlabs.funnyapp.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;

@Repository
public interface UserRepo extends JpaRepository<User, Long> {
    /** Raw (not yet encrypted) TOTP secrets, read past the converter (ADR-0049). */
    interface PlainMfaSecret {
        Long getId();
        String getMfaSecret();
    }

    @Query(value = "select id as id, mfa_secret as mfaSecret from users where mfa_secret is not null and mfa_secret not like 'v1:%'",
            nativeQuery = true)
    java.util.List<PlainMfaSecret> findPlainMfaSecrets();

    /** Stores the encrypted form only if the row still holds the plain value that was read (no lost update). */
    @org.springframework.transaction.annotation.Transactional
    @Modifying
    @Query(value = "update users set mfa_secret = :encrypted where id = :id and mfa_secret = :plain", nativeQuery = true)
    int replaceMfaSecret(@Param("id") Long id, @Param("plain") String plain, @Param("encrypted") String encrypted);

    User findAllByUserName(String email);
    User findAllById(Long id);

    /** Admin account search: case-insensitive contains on the email (stored in userName). */
    org.springframework.data.domain.Page<User> findByUserNameContainingIgnoreCase(String q, org.springframework.data.domain.Pageable pageable);

    /** Row lock for entitlement changes (Premium extension) so two payments cannot overwrite each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    java.util.Optional<User> findByIdForUpdate(@Param("id") Long id);

    /** Admin accounts that can receive admin notifications (not deleted). */
    @Query("select u from User u where u.role in (com.canhlabs.funnyapp.enums.UserRole.ADMIN, com.canhlabs.funnyapp.enums.UserRole.SUPER_ADMIN) and u.deletedAt is null")
    java.util.List<User> findActiveAdmins();

    @Modifying
    @Query("update User u set u.failedLoginCount = u.failedLoginCount + 1 where u.id = :id")
    int incrementFailedLoginCount(@Param("id") Long id);

    @Modifying
    @Query("update User u set u.failedLoginCount = 0, u.lockedUntil = :until where u.id = :id")
    int lockAccount(@Param("id") Long id, @Param("until") Instant until);

    @Modifying
    @Query("update User u set u.failedLoginCount = 0, u.lockedUntil = null where u.id = :id")
    int clearLoginFailures(@Param("id") Long id);
}
