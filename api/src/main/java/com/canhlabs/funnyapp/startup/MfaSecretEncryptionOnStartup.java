package com.canhlabs.funnyapp.startup;

import com.canhlabs.funnyapp.crypto.MfaSecretCipher;
import com.canhlabs.funnyapp.repo.UserRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Encrypts TOTP secrets still stored as plaintext (rows written before ADR-0049, or while no key was set).
 * Idempotent: runs on every start and does nothing once every row carries the {@code v1:} prefix.
 */
@Slf4j
@Component
public class MfaSecretEncryptionOnStartup {

    private final UserRepo userRepo;
    private final MfaSecretCipher cipher;

    public MfaSecretEncryptionOnStartup(UserRepo userRepo, MfaSecretCipher cipher) {
        this.userRepo = userRepo;
        this.cipher = cipher;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void encryptPlainSecrets() {
        if (!cipher.enabled()) {
            return;
        }
        try {
            int done = 0;
            for (UserRepo.PlainMfaSecret row : userRepo.findPlainMfaSecrets()) {
                done += userRepo.replaceMfaSecret(row.getId(), row.getMfaSecret(), cipher.encrypt(row.getMfaSecret()));
            }
            if (done > 0) {
                log.info("Encrypted {} plaintext MFA secret(s) (ADR-0049)", done);
            }
        } catch (RuntimeException e) {
            // never block startup: plaintext rows still verify, the next start retries
            log.error("Encrypting plaintext MFA secrets failed; will retry on next start", e);
        }
    }
}
