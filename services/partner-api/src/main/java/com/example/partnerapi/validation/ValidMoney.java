package com.example.partnerapi.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Class-level constraint on {@code Money}: the currency must be a real ISO 4217 code and the
 * amount must not have more decimal places than that currency allows
 * (INR/USD/EUR 2, JPY 0, BHD 3).
 *
 * <p>Rejecting {@code 10.555 INR} up front is better than silently rounding it: money
 * should never change value without the client knowing.
 *
 * <p>Violations are reported against the {@code currency} or {@code amount} property, so the
 * client sees {@code price.currency} / {@code price.amount} in the {@code errors} array.
 */
@Documented
@Constraint(validatedBy = ValidMoneyValidator.class)
@Target({ElementType.TYPE, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidMoney {

    /** @return default message (overridden per-violation by the validator) */
    String message() default "is not a valid monetary amount";

    /** @return validation groups */
    Class<?>[] groups() default {};

    /** @return payload */
    Class<? extends Payload>[] payload() default {};
}
