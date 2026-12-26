package com.canhlabs.funnyapp.startup;

import com.canhlabs.funnyapp.crypto.MfaSecretCipher;
import com.canhlabs.funnyapp.repo.UserRepo;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MfaSecretEncryptionOnStartupTest {

    private static final MfaSecretCipher CIPHER = new MfaSecretCipher(Base64.getEncoder().encodeToString(new byte[32]));

    private static UserRepo.PlainMfaSecret row(long id, String secret) {
        return new UserRepo.PlainMfaSecret() {
            public Long getId() { return id; }
            public String getMfaSecret() { return secret; }
        };
    }

    @Test
    void encryptsEveryPlaintextRowGuardedByItsOldValue() {
        UserRepo repo = mock(UserRepo.class);
        when(repo.findPlainMfaSecrets()).thenReturn(List.of(row(1, "AAAA"), row(2, "BBBB")));
        when(repo.replaceMfaSecret(anyLong(), anyString(), anyString())).thenReturn(1);

        new MfaSecretEncryptionOnStartup(repo, CIPHER).encryptPlainSecrets();

        verify(repo).replaceMfaSecret(eq(1L), eq("AAAA"), argThat(enc -> enc.startsWith("v1:") && CIPHER.decrypt(enc).equals("AAAA")));
        verify(repo).replaceMfaSecret(eq(2L), eq("BBBB"), argThat(enc -> enc.startsWith("v1:") && CIPHER.decrypt(enc).equals("BBBB")));
    }

    @Test
    void doesNothingWithoutAKey() {
        UserRepo repo = mock(UserRepo.class);
        new MfaSecretEncryptionOnStartup(repo, new MfaSecretCipher("")).encryptPlainSecrets();
        verifyNoInteractions(repo);
    }

    @Test
    void neverBlocksStartupWhenTheDatabaseFails() {
        UserRepo repo = mock(UserRepo.class);
        when(repo.findPlainMfaSecrets()).thenThrow(new IllegalStateException("db down"));
        assertThatCode(() -> new MfaSecretEncryptionOnStartup(repo, CIPHER).encryptPlainSecrets()).doesNotThrowAnyException();
        verify(repo, never()).replaceMfaSecret(any(), any(), any());
    }

    @Test
    void nothingToDoWhenEveryRowIsEncrypted() {
        UserRepo repo = mock(UserRepo.class);
        when(repo.findPlainMfaSecrets()).thenReturn(List.of());
        new MfaSecretEncryptionOnStartup(repo, CIPHER).encryptPlainSecrets();
        verify(repo, never()).replaceMfaSecret(any(), any(), any());
        assertThat(CIPHER.enabled()).isTrue();
    }
}
