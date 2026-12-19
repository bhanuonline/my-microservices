package com.example.partnerapi.validation;

import com.example.partnerapi.api.dto.Money;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.Currency;

/**
 * Implementation of {@link ValidMoney}. Null members are left to {@code @NotNull} on the fields
 * so each problem is reported once.
 */
public class ValidMoneyValidator implements ConstraintValidator<ValidMoney, Money> {

    @Override
    public boolean isValid(Money money, ConstraintValidatorContext ctx) {
        if (money == null || money.currency() == null || money.amount() == null) {
            return true;
        }
        Currency currency;
        try {
            currency = Currency.getInstance(money.currency());
        } catch (IllegalArgumentException e) {
            return violation(ctx, "currency", "must be an ISO 4217 currency code");
        }
        int allowed = Math.max(currency.getDefaultFractionDigits(), 0);
        if (money.amount().stripTrailingZeros().scale() > allowed) {
            return violation(ctx, "amount",
                    "must have at most %d decimal place(s) for %s".formatted(allowed, currency.getCurrencyCode()));
        }
        return true;
    }

    private static boolean violation(ConstraintValidatorContext ctx, String property, String message) {
        ctx.disableDefaultConstraintViolation();
        ctx.buildConstraintViolationWithTemplate(message).addPropertyNode(property).addConstraintViolation();
        return false;
    }
}
