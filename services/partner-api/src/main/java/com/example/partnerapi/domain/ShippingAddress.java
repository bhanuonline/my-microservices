package com.example.partnerapi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Delivery address, embedded in the order row (it has no identity of its own).
 *
 * @param recipient  name on the parcel
 * @param line1      street line
 * @param line2      optional second line
 * @param city       city
 * @param postalCode postal / ZIP code
 * @param country    ISO 3166-1 alpha-2 code
 */
@Embeddable
public record ShippingAddress(
        @Column(name = "ship_recipient", nullable = false, length = 100) String recipient,
        @Column(name = "ship_line1", nullable = false, length = 200) String line1,
        @Column(name = "ship_line2", length = 200) String line2,
        @Column(name = "ship_city", nullable = false, length = 100) String city,
        @Column(name = "ship_postal_code", nullable = false, length = 20) String postalCode,
        @JdbcTypeCode(SqlTypes.CHAR) @Column(name = "ship_country", nullable = false, length = 2) String country) {
}
