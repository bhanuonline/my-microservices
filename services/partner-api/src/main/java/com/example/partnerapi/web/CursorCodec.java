package com.example.partnerapi.web;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BadRequestException;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Encodes keyset positions as opaque, tamper-proof cursor strings.
 *
 * <p>Format: {@code base64url(payload) "." base64url(HMAC-SHA256(payload))} with payload
 * {@code v1|<epochSecond>|<nanos>|<id>|<filterHash>}.
 * <ul>
 *   <li><b>Opaque</b>: clients must treat it as a token, so the server is free to change the
 *       pagination strategy later (the {@code v1} prefix allows migration).</li>
 *   <li><b>Signed</b>: an edited cursor is rejected (400 {@code GEN-400-007}) instead of being
 *       trusted as input to a query.</li>
 *   <li><b>Bound to the filters</b>: using page 2's cursor with different filters is rejected,
 *       because the position would be meaningless in another result set.</li>
 * </ul>
 */
@Component
public class CursorCodec {

    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final SecretKeySpec key;

    /** @param properties supplies the HMAC secret */
    public CursorCodec(PartnerApiProperties properties) {
        this.key = new SecretKeySpec(properties.cursor().secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /**
     * A position in a {@code (createdAt DESC, id DESC)} ordering.
     *
     * @param createdAt createdAt of the last row returned
     * @param id        public id of that row
     */
    public record Position(Instant createdAt, UUID id) {
    }

    /**
     * @param position   last row of the current page
     * @param filterHash fingerprint of the query's filters
     * @return cursor string
     */
    public String encode(Position position, String filterHash) {
        String payload = "v1|" + position.createdAt().getEpochSecond() + "|" + position.createdAt().getNano()
                + "|" + position.id() + "|" + filterHash;
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        return ENC.encodeToString(bytes) + "." + ENC.encodeToString(hmac(bytes));
    }

    /**
     * @param cursor     client-supplied cursor; {@code null} means "first page"
     * @param filterHash fingerprint of the current query's filters
     * @return the position, or {@code null} for the first page
     * @throws BadRequestException (400 {@code GEN-400-007}) if the cursor is malformed, forged
     *                             or was issued for different filters
     */
    public Position decode(String cursor, String filterHash) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            int dot = cursor.indexOf('.');
            byte[] payload = DEC.decode(cursor.substring(0, dot));
            byte[] signature = DEC.decode(cursor.substring(dot + 1));
            if (!MessageDigest.isEqual(hmac(payload), signature)) {     // constant-time compare
                throw invalid("is not a cursor issued by this API");
            }
            String[] parts = new String(payload, StandardCharsets.UTF_8).split("\\|");
            if (parts.length != 5 || !"v1".equals(parts[0])) {
                throw invalid("has an unsupported format");
            }
            if (!parts[4].equals(filterHash)) {
                throw invalid("was issued for different filters; restart from the first page");
            }
            return new Position(Instant.ofEpochSecond(Long.parseLong(parts[1]), Long.parseLong(parts[2])),
                    UUID.fromString(parts[3]));
        } catch (BadRequestException e) {
            throw e;
        } catch (RuntimeException e) {          // bad base64, missing '.', bad numbers/UUID
            throw invalid("is malformed");
        }
    }

    private byte[] hmac(byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    private static BadRequestException invalid(String why) {
        return new BadRequestException(ErrorCode.INVALID_CURSOR, "cursor", why);
    }
}
