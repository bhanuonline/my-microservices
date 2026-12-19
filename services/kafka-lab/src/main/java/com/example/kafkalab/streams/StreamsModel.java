package com.example.kafkalab.streams;

import java.math.BigDecimal;

/**
 * Phase 8 value types (JSON on the wire via {@code JsonSerde}).
 *
 * <pre>
 * inputs : Order (key orderId) · Payment (key orderId) · Customer (key customerId, compacted) · Product (key productId, compacted)
 * outputs: EnrichedOrder (key customerId) · CustomerTotals (key customerId) · PaidOrder (key orderId)
 * </pre>
 */
public final class StreamsModel {

    private StreamsModel() {
    }

    public record Order(String orderId, String customerId, String productId, int quantity, BigDecimal amount) {
    }

    public record Payment(String paymentId, String orderId, BigDecimal amount) {
    }

    public record Customer(String customerId, String name, String tier) {
    }

    public record Product(String productId, String name, String category) {
    }

    /** Order + product (GlobalKTable lookup) + customer (KTable join). Missing side → "UNKNOWN". */
    public record EnrichedOrder(String orderId, String customerId, String customerName, String tier,
                                String productId, String productName, String category,
                                int quantity, BigDecimal amount) {

        static final String UNKNOWN = "UNKNOWN";

        static EnrichedOrder of(Order o, Product p) {
            return new EnrichedOrder(o.orderId(), o.customerId(), null, UNKNOWN, o.productId(),
                    p == null ? null : p.name(), p == null ? UNKNOWN : p.category(), o.quantity(), o.amount());
        }

        EnrichedOrder withCustomer(Customer c) {
            return new EnrichedOrder(orderId, customerId, c == null ? null : c.name(), c == null ? UNKNOWN : c.tier(),
                    productId, productName, category, quantity, amount);
        }
    }

    /** Running aggregate per customer — the value of the {@code customer-totals} state store. */
    public record CustomerTotals(String customerId, long orders, BigDecimal totalSpend, String tier) {

        static CustomerTotals empty() {
            return new CustomerTotals(null, 0, BigDecimal.ZERO, null);
        }

        CustomerTotals add(String customerId, EnrichedOrder e) {
            return new CustomerTotals(customerId, orders + 1, totalSpend.add(e.amount()), e.tier());
        }
    }

    /** Result of the order ⋈ payment windowed stream-stream join. */
    public record PaidOrder(String orderId, String customerId, BigDecimal orderAmount, String paymentId,
                            BigDecimal paidAmount, boolean amountMatches) {

        static PaidOrder of(Order o, Payment p) {
            return new PaidOrder(o.orderId(), o.customerId(), o.amount(), p.paymentId(), p.amount(),
                    o.amount().compareTo(p.amount()) == 0);
        }
    }
}
