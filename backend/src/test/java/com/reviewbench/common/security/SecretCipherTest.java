package com.reviewbench.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class SecretCipherTest {

    private static String key(int fill) {
        byte[] b = new byte[32];
        java.util.Arrays.fill(b, (byte) fill);
        return Base64.getEncoder().encodeToString(b);
    }

    @Test
    void roundTripsAndNeverStoresPlaintext() {
        var c = new SecretCipher(key(7));
        String stored = c.encrypt("sk-live-123", "provider-a");
        assertThat(stored).startsWith("v2:").doesNotContain("sk-live-123");
        assertThat(c.decrypt(stored, "provider-a")).isEqualTo("sk-live-123");
    }

    @Test
    void sameSecretEncryptsDifferentlyEachTime() {
        var c = new SecretCipher(key(7));
        assertThat(c.encrypt("x", "p")).isNotEqualTo(c.encrypt("x", "p"));
    }

    @Test
    void ciphertextIsBoundToItsProvider() {
        var c = new SecretCipher(key(7));
        String stored = c.encrypt("x", "provider-a");
        assertThatThrownBy(() -> c.decrypt(stored, "provider-b")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void wrongKeyAndTamperingAreRejected() {
        String stored = new SecretCipher(key(7)).encrypt("x", "p");
        assertThatThrownBy(() -> new SecretCipher(key(8)).decrypt(stored, "p")).isInstanceOf(IllegalStateException.class);

        String[] parts = stored.split(":", 3);
        byte[] raw = Base64.getDecoder().decode(parts[2]);
        raw[raw.length - 1] ^= 1;
        String tampered = parts[0] + ":" + parts[1] + ":" + Base64.getEncoder().encodeToString(raw);
        assertThatThrownBy(() -> new SecretCipher(key(7)).decrypt(tampered, "p")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecretCipher(key(7)).decrypt("garbage", "p")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void disabledWithoutKeyAndRefusesToEncrypt() {
        var c = new SecretCipher("");
        assertThat(c.isEnabled()).isFalse();
        assertThatThrownBy(() -> c.encrypt("x", "p")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REVIEWBENCH_SECRET_KEY");
    }

    @Test
    void rejectsMalformedKeys() {
        assertThatThrownBy(() -> new SecretCipher("not base64 !!")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecretCipher(Base64.getEncoder().encodeToString(new byte[16])))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
    }

    // ---- rotation ---------------------------------------------------------------------------------------------

    @Test
    void valuesStateWhichKeyWroteThemAndOnlyThatKeyIsNeededToRead() {
        var a = new SecretCipher(key(1));
        String stored = a.encrypt("secret-value", "p");
        assertThat(stored).startsWith("v2:" + a.currentKeyId() + ":");
        assertThat(a.currentKeyId()).hasSize(8).matches("[0-9a-f]{8}");
        assertThat(a.needsRotation(stored)).isFalse();
    }

    @Test
    void afterRotatingTheKeyOldValuesStillDecryptViaThePreviousKeyAndAreFlagged() {
        var oldCipher = new SecretCipher(key(1));
        String oldValue = oldCipher.encrypt("secret-value", "p");

        var rotated = new SecretCipher(key(2), key(1));
        assertThat(rotated.decrypt(oldValue, "p")).isEqualTo("secret-value");
        assertThat(rotated.needsRotation(oldValue)).isTrue();

        String fresh = rotated.encrypt(rotated.decrypt(oldValue, "p"), "p");
        assertThat(fresh).startsWith("v2:" + rotated.currentKeyId() + ":");
        assertThat(rotated.needsRotation(fresh)).isFalse();

        var newOnly = new SecretCipher(key(2));
        assertThat(newOnly.decrypt(fresh, "p")).isEqualTo("secret-value");
        assertThatThrownBy(() -> newOnly.decrypt(oldValue, "p")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(oldCipher.currentKeyId()).hasMessageContaining("not configured");
    }

    @Test
    void legacyV1ValuesAreReadAndFlaggedForRotation() throws Exception {
        // Reproduce the pre-rotation format: v1:base64(iv || ct) with the same AAD binding.
        byte[] raw = Base64.getDecoder().decode(key(5));
        byte[] iv = new byte[12];
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(raw, "AES"),
                new javax.crypto.spec.GCMParameterSpec(128, iv));
        c.updateAAD("p".getBytes());
        byte[] ct = c.doFinal("legacy-secret".getBytes());
        byte[] all = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(ct, 0, all, iv.length, ct.length);
        String legacy = "v1:" + Base64.getEncoder().encodeToString(all);

        var cipher = new SecretCipher(key(5));
        assertThat(cipher.decrypt(legacy, "p")).isEqualTo("legacy-secret");
        assertThat(cipher.needsRotation(legacy)).isTrue();
        // After a key change the legacy value is still readable through the previous key.
        assertThat(new SecretCipher(key(6), key(5)).decrypt(legacy, "p")).isEqualTo("legacy-secret");
    }

    @Test
    void providerBindingSurvivesRotation() {
        var rotated = new SecretCipher(key(2), key(1));
        String fresh = rotated.encrypt("x", "provider-a");
        assertThatThrownBy(() -> rotated.decrypt(fresh, "provider-b")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void misconfiguredKeyPairsAreRejected() {
        assertThatThrownBy(() -> new SecretCipher("", key(1))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PREVIOUS is set without");
        assertThatThrownBy(() -> new SecretCipher(key(1), key(1))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must differ");
        assertThatThrownBy(() -> new SecretCipher(key(1), "not base64 !!")).isInstanceOf(IllegalStateException.class);
    }
}
