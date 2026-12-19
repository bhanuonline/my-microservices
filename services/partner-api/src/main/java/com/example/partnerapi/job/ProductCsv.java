package com.example.partnerapi.job;

import com.example.partnerapi.api.dto.CreateProductRequest;
import com.example.partnerapi.api.dto.Money;
import com.example.partnerapi.domain.ProductStatus;
import com.example.partnerapi.error.FieldViolation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The product-import CSV format.
 *
 * <pre>
 * sku,name,category,price_amount,price_currency,stock_quantity[,description][,status]
 * LAP-AIR-13,Laptop Air 13,ELECTRONICS,89999.00,INR,25,"Light, 13-inch",ACTIVE
 * </pre>
 * Column order is free; names are case-insensitive. Rows map onto the same
 * {@link CreateProductRequest} as {@code POST /v1/products}, so one set of validation rules
 * applies to both channels.
 */
public final class ProductCsv {

    /** Columns that must be present. */
    public static final List<String> REQUIRED = List.of("sku", "name", "category", "price_amount", "price_currency", "stock_quantity");
    /** Columns that may be present. */
    public static final List<String> OPTIONAL = List.of("description", "status");

    private final Map<String, Integer> index;

    private ProductCsv(Map<String, Integer> index) {
        this.index = index;
    }

    /**
     * @param header first record
     * @param problems receives header problems (missing / unknown / duplicate columns)
     * @return the column layout, valid only when {@code problems} stays empty
     */
    public static ProductCsv fromHeader(List<String> header, List<FieldViolation> problems) {
        Map<String, Integer> index = new HashMap<>();
        Set<String> allowed = new LinkedHashSet<>(REQUIRED);
        allowed.addAll(OPTIONAL);
        for (int i = 0; i < header.size(); i++) {
            String name = header.get(i).trim().toLowerCase(Locale.ROOT);
            if (!allowed.contains(name)) {
                problems.add(new FieldViolation("header", "unknown column '%s'; allowed: %s"
                        .formatted(abbreviate(header.get(i)), String.join(", ", allowed))));
            } else if (index.putIfAbsent(name, i) != null) {
                problems.add(new FieldViolation("header", "duplicate column '%s'".formatted(name)));
            }
        }
        for (String required : REQUIRED) {
            if (!index.containsKey(required)) {
                problems.add(new FieldViolation("header", "missing required column '%s'".formatted(required)));
            }
        }
        return new ProductCsv(index);
    }

    /** @return number of columns expected per row */
    public int width() {
        return index.values().stream().mapToInt(i -> i + 1).max().orElse(0);
    }

    /**
     * @param cells    one data row
     * @param problems receives conversion problems (non-numeric amount, unknown status ...)
     * @return request to validate, or {@code null} if conversion failed
     */
    public CreateProductRequest toRequest(List<String> cells, List<FieldViolation> problems) {
        BigDecimal amount = decimal(cells, "price_amount", "price.amount", problems);
        Integer stock = integer(cells, "stock_quantity", "stockQuantity", problems);
        ProductStatus status = null;
        String statusText = cell(cells, "status");
        if (statusText != null) {
            try {
                status = ProductStatus.valueOf(statusText);
            } catch (IllegalArgumentException e) {
                problems.add(new FieldViolation("status", "must be one of DRAFT, ACTIVE, OUT_OF_STOCK, DISCONTINUED"));
            }
        }
        if (!problems.isEmpty()) {
            return null;
        }
        String currency = cell(cells, "price_currency");
        return new CreateProductRequest(cell(cells, "sku"), cell(cells, "name"), cell(cells, "description"),
                cell(cells, "category"), amount == null && currency == null ? null : new Money(amount, currency),
                stock, status);
    }

    private String cell(List<String> cells, String column) {
        Integer i = index.get(column);
        if (i == null || i >= cells.size()) {
            return null;
        }
        String v = cells.get(i).trim();
        return v.isEmpty() ? null : v;
    }

    private BigDecimal decimal(List<String> cells, String column, String field, List<FieldViolation> problems) {
        String v = cell(cells, column);
        if (v == null) {
            return null;
        }
        try {
            return new BigDecimal(v);
        } catch (NumberFormatException e) {
            problems.add(new FieldViolation(field, "must be a decimal number such as 10.50"));
            return null;
        }
    }

    private Integer integer(List<String> cells, String column, String field, List<FieldViolation> problems) {
        String v = cell(cells, column);
        if (v == null) {
            return null;
        }
        try {
            return Integer.valueOf(v);
        } catch (NumberFormatException e) {
            problems.add(new FieldViolation(field, "must be a whole number"));
            return null;
        }
    }

    private static String abbreviate(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }
}
