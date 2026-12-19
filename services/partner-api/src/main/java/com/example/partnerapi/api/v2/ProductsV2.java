package com.example.partnerapi.api.v2;

import com.example.partnerapi.api.dto.CreateProductRequest;
import com.example.partnerapi.api.dto.Money;
import com.example.partnerapi.api.dto.ProductResponse;
import com.example.partnerapi.api.dto.ReplaceProductRequest;
import com.example.partnerapi.api.v2.dto.CreateProductV2Request;
import com.example.partnerapi.api.v2.dto.MoneyV2;
import com.example.partnerapi.api.v2.dto.ProductUpdateV2;
import com.example.partnerapi.api.v2.dto.ProductV2;
import com.example.partnerapi.service.ProductService;

import java.math.BigDecimal;
import java.util.Currency;

/**
 * Translation between v2 representations and the domain's (v1-shaped) commands and views.
 * This is the whole cost of v2: one adapter, no second domain model, no data migration. Both
 * versions read and write the same rows, so a partner can migrate one call at a time.
 */
final class ProductsV2 {

    /** Merge patches in v2 terms. */
    static final ProductService.PatchView<ProductUpdateV2> PATCH_VIEW = new ProductService.PatchView<>() {
        @Override
        public Class<ProductUpdateV2> type() {
            return ProductUpdateV2.class;
        }

        @Override
        public ProductUpdateV2 toView(ReplaceProductRequest c) {
            return new ProductUpdateV2(c.name(), c.description(), c.category(), toV2(c.price()), c.stockQuantity(), c.status());
        }

        @Override
        public ReplaceProductRequest fromView(ProductUpdateV2 v) {
            return new ReplaceProductRequest(v.name(), v.description(), v.category(), toV1(v.price()), v.stockQuantity(), v.status());
        }
    };

    private ProductsV2() {
    }

    static ProductV2 toV2(ProductResponse p) {
        return new ProductV2(p.id(), p.sku(), p.name(), p.description(), p.category(), toV2(p.price()),
                p.stockQuantity(), p.status(), p.createdAt(), p.updatedAt());
    }

    static CreateProductRequest toV1(CreateProductV2Request r) {
        return new CreateProductRequest(r.sku(), r.name(), r.description(), r.category(), toV1(r.price()), r.stockQuantity(), r.status());
    }

    /** Exact: v1 amounts never have more decimals than the currency's minor unit. */
    static MoneyV2 toV2(Money m) {
        int digits = digits(m.currency());
        return new MoneyV2(m.amount().setScale(digits).unscaledValue().longValueExact(), m.currency());
    }

    static Money toV1(MoneyV2 m) {
        return new Money(BigDecimal.valueOf(m.amountMinor(), digits(m.currency())), m.currency());
    }

    private static int digits(String currency) {
        return Math.max(Currency.getInstance(currency).getDefaultFractionDigits(), 0);
    }
}
