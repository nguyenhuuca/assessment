package com.canhlabs.funnyapp.crypto;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Encrypts {@code users.mfa_secret} on write and decrypts it on read (ADR-0049). Hibernate gets this converter
 * from Spring's bean container, so the cipher is constructor-injected.
 */
@Converter
public class MfaSecretConverter implements AttributeConverter<String, String> {

    private final MfaSecretCipher cipher;

    public MfaSecretConverter(MfaSecretCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String convertToDatabaseColumn(String plain) {
        return cipher.encrypt(plain);
    }

    @Override
    public String convertToEntityAttribute(String stored) {
        return cipher.decrypt(stored);
    }
}
