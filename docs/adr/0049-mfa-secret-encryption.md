# ADR-0049: Encrypt TOTP (MFA) secrets at rest

## Metadata

**Status:** Accepted · **Date:** 2026-12-26 · **Deciders:** owner · **Tags:** security, auth, mfa, data-model
**Related PRD:** N/A · **Supersedes:** N/A · **Superseded By:** N/A
**Plan:** N/A (small change, tasks in `TASKS.md`)

**Tech Strategy:** ✅ Follows Golden Path (JPA, JDK crypto, env var config, no new dependency)

---

## Context

`users.mfa_secret` holds each user's TOTP shared secret as plain Base32 (`20250601001-add-mfa.sql`, `entity/User.java`). Anyone who reads the database, a backup (the nightly Drive backup, ADR-0039) or a dump can generate valid one-time codes for every MFA user, which turns the second factor into nothing (CWE-312, cleartext storage of sensitive information). Prod Postgres was reachable from the internet until the 2026-12-06 pentest, so a database read is a realistic threat.

TOTP needs the secret itself to verify a code, so it cannot be hashed like a password; it has to be encrypted reversibly with a key that lives outside the database.

---

## Decision Drivers

- A database read, backup or dump alone must not reveal any secret.
- The key lives outside the database and outside the repo (env var, like `JWT_SECRET`).
- Existing MFA users keep working with no re-enrolment.
- One place encrypts and decrypts: services keep handling plain secrets.
- No new dependency.

---

## Considered Options

1. **AES-256-GCM in a JPA `AttributeConverter`, key from `MFA_ENC_KEY`** (chosen).
2. Encrypt in each service that reads or writes `mfaSecret` (`UserServiceImpl`, `UserSettingsServiceImpl`, `PasswordLoginServiceImpl`, `AdminAccountServiceImpl`): four places to keep right, easy to miss in a fifth.
3. Postgres `pgcrypto`: the key would travel in SQL to the database and show up in its logs and `pg_stat_statements`; it also needs raw SQL in the persistence path.
4. Derive the key from `JWT_SECRET`: one secret fewer to manage, but rotating the JWT key would lock out every MFA user, and a JWT key leak would also expose the secrets.

---

## Decision

- `crypto/MfaSecretCipher`: AES-256-GCM (JDK `javax.crypto`), a fresh 12-byte random IV per write, 128-bit tag, fixed AAD `funnyapp:mfa_secret`. Stored form: `v1:` + Base64(IV ‖ ciphertext ‖ tag), about 83 characters, which fits the existing `VARCHAR(255)`. The `v1:` prefix leaves room for a key or algorithm change later.
- Key: `app.mfa.enc-key` = env `MFA_ENC_KEY`, Base64 of 32 random bytes (`openssl rand -base64 32`), separate from `JWT_SECRET`. A key that is set but not 32 bytes fails startup.
- `crypto/MfaSecretConverter` (`@Convert` on `User.mfaSecret`) encrypts on write and decrypts on read. A value without the prefix is legacy plaintext and is returned as is, so the rollout needs no downtime.
- On `ApplicationReadyEvent`, `startup/MfaSecretEncryptionOnStartup` encrypts every remaining plaintext value (`UserRepo.findPlainMfaSecrets` + a conditional `update … where mfa_secret = :plain`). It is idempotent and runs on every start.
- No key (local dev, tests): secrets stay plaintext and a WARN is logged at startup. An encrypted value with no key configured fails loudly instead of being treated as a wrong code.

---

## Consequences

- ✅ A database read, backup or dump no longer reveals TOTP secrets.
- ✅ Services and tests keep handling plain secrets; encryption lives in one converter.
- ⚠️ `MFA_ENC_KEY` must be in `/opt/funnyapp/.env` **before** this build starts on prod, or secrets stay plaintext (WARN). Losing the key after encryption locks out every MFA user: they would need an admin MFA reset (`AdminAccountServiceImpl`) and a new enrolment. Keep a copy of the key in the password manager, not in the repo.
- ⚠️ Key rotation is not automated; a `v2:` prefix plus a re-encrypt pass is the path when it is needed.
- Rollback: an older build reads `v1:…` as a Base32 secret and every MFA login fails. Rolling back needs a one-off decrypt first, so roll forward instead.
