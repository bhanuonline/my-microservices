package com.example.partnerapi.webhook;

import com.example.partnerapi.config.PartnerApiProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts webhook signing secrets at rest with AES-256-GCM.
 *
 * <p>Signing secrets must be <i>recoverable</i> (we compute HMACs with them), so unlike
 * passwords they cannot be hashed. GCM gives confidentiality and integrity; the subscription
 * id is bound in as associated data, so a ciphertext copied onto another row fails to decrypt.
 * Format: {@code v1:} + base64(12-byte IV ‖ ciphertext ‖ tag). The version prefix allows key
 * rotation (re-encrypt under {@code v2:} with a new key) without a flag day.
 */
@Component
public class SecretCipher {

    private static final String PREFIX = "v1:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    /** @param properties supplies the base64 key; anything but 32 bytes fails startup */
    public SecretCipher(PartnerApiProperties properties) {
        byte[] raw = Base64.getDecoder().decode(properties.webhooks().encryptionKey());
        if (raw.length != 32) {
            throw new IllegalStateException("partner-api.webhooks.encryption-key must be 32 bytes (base64)");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    /**
     * @param plaintext secret
     * @param context   associated data (the subscription id)
     * @return {@code v1:...}
     */
    public String encrypt(String plaintext, String context) {
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @param ciphertext {@code v1:...}
     * @param context    the same associated data used to encrypt
     * @return the secret
     */
    public String decrypt(String ciphertext, String context) {
        if (!ciphertext.startsWith(PREFIX)) {
            throw new IllegalStateException("Unknown secret encoding");
        }
        try {
            byte[] all = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, 12));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Secret cannot be decrypted (wrong key or tampered row)", e);
        }
    }
}
