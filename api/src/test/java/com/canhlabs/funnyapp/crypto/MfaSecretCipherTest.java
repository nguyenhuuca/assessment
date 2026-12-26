package com.canhlabs.funnyapp.crypto;

import com.canhlabs.funnyapp.entity.User;
import jakarta.persistence.Convert;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MfaSecretCipherTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String OTHER_KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
    private static final String SECRET = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP";

    @Test
    void roundTripsAndNeverStoresThePlainSecret() {
        MfaSecretCipher cipher = new MfaSecretCipher(KEY);
        String stored = cipher.encrypt(SECRET);

        assertThat(cipher.enabled()).isTrue();
        assertThat(stored).startsWith("v1:").doesNotContain(SECRET);
        assertThat(stored.length()).isLessThanOrEqualTo(255); // fits users.mfa_secret VARCHAR(255)
        assertThat(cipher.decrypt(stored)).isEqualTo(SECRET);
    }

    @Test
    void usesAFreshIvForEveryWrite() {
        MfaSecretCipher cipher = new MfaSecretCipher(KEY);
        assertThat(cipher.encrypt(SECRET)).isNotEqualTo(cipher.encrypt(SECRET));
    }

    @Test
    void readsLegacyPlaintextAsIsAndDoesNotEncryptTwice() {
        MfaSecretCipher cipher = new MfaSecretCipher(KEY);
        assertThat(cipher.decrypt(SECRET)).isEqualTo(SECRET);
        String stored = cipher.encrypt(SECRET);
        assertThat(cipher.encrypt(stored)).isEqualTo(stored);
        assertThat(cipher.encrypt(null)).isNull();
        assertThat(cipher.decrypt(null)).isNull();
    }

    @Test
    void failsOnAWrongKeyOrATamperedValueWithoutLeakingIt() {
        String stored = new MfaSecretCipher(KEY).encrypt(SECRET);

        assertThatThrownBy(() -> new MfaSecretCipher(OTHER_KEY).decrypt(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(stored);

        char last = stored.charAt(stored.length() - 3);
        String tampered = stored.substring(0, stored.length() - 3) + (last == 'A' ? 'B' : 'A') + stored.substring(stored.length() - 2);
        MfaSecretCipher cipher = new MfaSecretCipher(KEY);
        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("v1:AAAA")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("v1:not base64!")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutAKeyStoresPlaintextButRefusesToReadAnEncryptedValue() {
        MfaSecretCipher off = new MfaSecretCipher("");
        assertThat(off.enabled()).isFalse();
        assertThat(off.encrypt(SECRET)).isEqualTo(SECRET);
        assertThat(new MfaSecretCipher(null).enabled()).isFalse();

        String stored = new MfaSecretCipher(KEY).encrypt(SECRET);
        assertThatThrownBy(() -> off.decrypt(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MFA_ENC_KEY");
    }

    @Test
    void rejectsAKeyThatIsNot32BytesOrNotBase64() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new MfaSecretCipher(shortKey)).isInstanceOf(IllegalStateException.class).hasMessageContaining("32");
        assertThatThrownBy(() -> new MfaSecretCipher("%%%")).isInstanceOf(IllegalStateException.class).hasMessageContaining("Base64");
    }

    @Test
    void converterEncryptsOnWriteAndDecryptsOnRead() {
        MfaSecretConverter converter = new MfaSecretConverter(new MfaSecretCipher(KEY));
        String column = converter.convertToDatabaseColumn(SECRET);
        assertThat(column).startsWith("v1:");
        assertThat(converter.convertToEntityAttribute(column)).isEqualTo(SECRET);
        assertThat(MfaSecretCipher.isEncrypted(column)).isTrue();
        assertThat(MfaSecretCipher.isEncrypted(SECRET)).isFalse();
    }

    @Test
    void userMfaSecretGoesThroughTheConverter() throws NoSuchFieldException {
        Convert convert = User.class.getDeclaredField("mfaSecret").getAnnotation(Convert.class);
        assertThat(convert).as("User.mfaSecret must keep @Convert(MfaSecretConverter), ADR-0049").isNotNull();
        assertThat(convert.converter()).isEqualTo(MfaSecretConverter.class);
    }
}
