package com.reviewbench.common.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM encryption for stored credentials.
 *
 * <p>Format {@code v2:<keyId>:base64(iv || ciphertext+tag)} where keyId is the first 8 hex chars of SHA-256 of the key,
 * so a stored value says which key encrypted it. The legacy {@code v1:base64(...)} format (no key id) is still readable.
 * The provider key is bound as associated data, so a ciphertext copied to another provider's row fails to decrypt.
 *
 * <p>Rotation: configure the new key as the current key and the old one as the <em>previous</em> key (decrypt only). New
 * writes always use the current key; {@link #needsRotation} flags values that do not, so they can be re-encrypted. With
 * no current key the cipher is disabled and refuses to encrypt, so secrets are never stored in plaintext.
 */
public class SecretCipher {

    private static final String V1 = "v1:";
    private static final String V2 = "v2:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private record Key(SecretKeySpec spec, String id) {}

    private final Key current;
    private final Key previous;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(String base64Key) {
        this(base64Key, null);
    }

    public SecretCipher(String base64Key, String base64PreviousKey) {
        this.current = parse(base64Key, "REVIEWBENCH_SECRET_KEY");
        this.previous = parse(base64PreviousKey, "REVIEWBENCH_SECRET_KEY_PREVIOUS");
        if (current == null && previous != null) {
            throw new IllegalStateException("REVIEWBENCH_SECRET_KEY_PREVIOUS is set without REVIEWBENCH_SECRET_KEY");
        }
        if (current != null && previous != null && current.id().equals(previous.id())) {
            throw new IllegalStateException("REVIEWBENCH_SECRET_KEY_PREVIOUS must differ from REVIEWBENCH_SECRET_KEY");
        }
    }

    public boolean isEnabled() {
        return current != null;
    }

    public String currentKeyId() {
        requireEnabled();
        return current.id();
    }

    public String encrypt(String plaintext, String context) {
        requireEnabled();
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, current.spec(), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return V2 + current.id() + ":" + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public String decrypt(String stored, String context) {
        requireEnabled();
        if (stored == null) {
            throw new IllegalStateException("Unrecognized secret format");
        }
        if (stored.startsWith(V2)) {
            String[] parts = stored.split(":", 3);
            if (parts.length != 3) {
                throw new IllegalStateException("Unrecognized secret format");
            }
            Key key = keyFor(parts[1]);
            if (key == null) {
                throw new IllegalStateException(
                        "Secret was encrypted with key " + parts[1] + ", which is not configured (current or previous)");
            }
            return open(parts[2], key, context);
        }
        if (stored.startsWith(V1)) {
            String payload = stored.substring(V1.length());
            try {
                return open(payload, current, context);
            } catch (IllegalStateException e) {
                if (previous != null) {
                    return open(payload, previous, context);
                }
                throw e;
            }
        }
        throw new IllegalStateException("Unrecognized secret format");
    }

    /** True when the value was not written with the current key in the current format. */
    public boolean needsRotation(String stored) {
        requireEnabled();
        return stored != null && !stored.startsWith(V2 + current.id() + ":");
    }

    private Key keyFor(String id) {
        if (current.id().equals(id)) {
            return current;
        }
        return previous != null && previous.id().equals(id) ? previous : null;
    }

    private static String open(String base64Payload, Key key, String context) {
        try {
            byte[] in = Base64.getDecoder().decode(base64Payload);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key.spec(), new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(in, IV_BYTES, in.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Secret could not be decrypted (wrong key or tampered data)");
        }
    }

    private static Key parse(String base64, String name) {
        if (base64 == null || base64.isBlank()) {
            return null;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(name + " must be base64", e);
        }
        if (raw.length != 32) {
            throw new IllegalStateException(name + " must decode to exactly 32 bytes (got " + raw.length + ")");
        }
        try {
            String id = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)).substring(0, 8);
            return new Key(new SecretKeySpec(raw, "AES"), id);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private void requireEnabled() {
        if (current == null) {
            throw new IllegalStateException("Credential storage is disabled: set REVIEWBENCH_SECRET_KEY (base64, 32 bytes)");
        }
    }
}
