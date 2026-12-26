package com.canhlabs.funnyapp.entity;

import com.canhlabs.funnyapp.crypto.MfaSecretConverter;
import com.canhlabs.funnyapp.enums.UserRole;
import com.canhlabs.funnyapp.enums.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@Entity
@Table(name = "Users")
public class User extends BaseDomain {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "user_name")
    private String userName;

    @Column(name = "password")
    private String password;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "mfa_enabled", nullable = false)
    @Builder.Default
    private boolean mfaEnabled = false;

    /** TOTP secret; AES-GCM encrypted at rest by the converter, plain in memory (ADR-0049). */
    @Column(name = "mfa_secret")
    @Convert(converter = MfaSecretConverter.class)
    private String mfaSecret;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    @Builder.Default // without it Lombok's builder leaves role null -> NOT NULL violation on signup
    private UserRole role = UserRole.USER;

    @Column(name = "permissions", nullable = false)
    @Builder.Default
    private int permissions = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "password_set_at")
    private Instant passwordSetAt;

    @Column(name = "failed_login_count", nullable = false)
    @Builder.Default // builder ignores field initialisers; see ee6ad36
    private int failedLoginCount = 0;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "credentials_version", nullable = false)
    @Builder.Default
    private int credentialsVersion = 0;

    /** Premium access ends here; null means never bought. */
    @Column(name = "premium_until")
    private Instant premiumUntil;

    /** True while the Premium period has not ended at {@code now}. */
    public boolean isPremium(Instant now) {
        return premiumUntil != null && premiumUntil.isAfter(now);
    }

}