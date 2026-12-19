package com.example.partnerapi.service;

import com.example.partnerapi.api.dto.Money;
import com.example.partnerapi.csv.CsvWriter;
import com.example.partnerapi.domain.Order;
import com.example.partnerapi.domain.OrderItem;
import com.example.partnerapi.domain.OrderStatus;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BusinessRuleViolationException;
import com.example.partnerapi.repository.OrderRepository;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Reads large order sets in constant memory, for both the synchronous streaming export and
 * the asynchronous report job.
 *
 * <p>Orders are scanned in <b>keyset chunks</b> (the same index-backed query as cursor
 * pagination) with one short read-only transaction per chunk, instead of one huge result set
 * or a long-lived database cursor:
 * <ul>
 *   <li>memory stays bounded by the chunk size, whatever the export size;</li>
 *   <li>no transaction or connection is held open while a slow client reads the stream;</li>
 *   <li>order lines are batch-fetched ({@code @BatchSize}), so a chunk is 1 + ⌈n/100⌉ queries.</li>
 * </ul>
 */
@Service
public class OrderExportService {

    /** Header of the order-lines CSV (one row per order line). */
    public static final List<String> CSV_HEADER = List.of("order_id", "external_reference", "status", "created_at",
            "currency", "order_total", "line_no", "product_id", "sku", "name", "quantity", "unit_price", "line_total");

    private static final int CHUNK = 500;

    private final OrderRepository orders;
    private final TransactionTemplate readOnly;

    /**
     * @param orders    order persistence
     * @param txManager transactions
     */
    public OrderExportService(OrderRepository orders, PlatformTransactionManager txManager) {
        this.orders = orders;
        this.readOnly = new TransactionTemplate(txManager);
        this.readOnly.setReadOnly(true);
    }

    /**
     * Export filter.
     *
     * @param createdFrom inclusive lower bound
     * @param createdTo   exclusive upper bound
     * @param statuses    statuses to include; empty = all
     */
    public record Filter(Instant createdFrom, Instant createdTo, List<OrderStatus> statuses) {

        /**
         * @param maxWindow longest allowed {@code createdTo - createdFrom}
         * @throws BusinessRuleViolationException 422 {@code JOB-422-001} when the window is missing, inverted or too long
         */
        public void requireWindow(Duration maxWindow) {
            if (createdFrom == null || createdTo == null || !createdFrom.isBefore(createdTo)) {
                throw new BusinessRuleViolationException(ErrorCode.INVALID_EXPORT_WINDOW,
                        "createdFrom and createdTo are required, and createdFrom must be before createdTo");
            }
            if (Duration.between(createdFrom, createdTo).compareTo(maxWindow) > 0) {
                throw new BusinessRuleViolationException(ErrorCode.INVALID_EXPORT_WINDOW,
                        "The time window may span at most %d days".formatted(maxWindow.toDays()));
            }
        }

        List<OrderStatus> effectiveStatuses() {
            return statuses == null || statuses.isEmpty() ? Arrays.asList(OrderStatus.values()) : statuses;
        }
    }

    /** Receives one chunk of orders, inside a read-only transaction. */
    @FunctionalInterface
    public interface ChunkConsumer {
        /**
         * @param chunk orders, newest first, lines loadable
         * @throws IOException when the destination fails (aborts the export)
         */
        void accept(List<Order> chunk) throws IOException;
    }

    /**
     * @param partnerId owner
     * @param filter    filter
     * @return number of matching orders
     */
    public long count(String partnerId, Filter filter) {
        return orders.countFiltered(partnerId, filter.effectiveStatuses(), filter.createdFrom(), filter.createdTo());
    }

    /**
     * Visits all matching orders, newest first, chunk by chunk.
     *
     * @param partnerId owner
     * @param filter    filter
     * @param consumer  chunk callback
     * @throws IOException from the consumer
     */
    public void forEachChunk(String partnerId, Filter filter, ChunkConsumer consumer) throws IOException {
        forEachChunk(partnerId, filter, consumer, n -> { });
    }

    /**
     * As {@link #forEachChunk(String, Filter, ChunkConsumer)}, with a callback after each chunk's
     * transaction has ended (for progress updates, which must not run in a read-only transaction).
     *
     * @param partnerId  owner
     * @param filter     filter
     * @param consumer   chunk callback
     * @param afterChunk receives the number of orders visited so far
     * @throws IOException from the consumer
     */
    public void forEachChunk(String partnerId, Filter filter, ChunkConsumer consumer,
                             java.util.function.IntConsumer afterChunk) throws IOException {
        int visited = 0;
        Instant afterCreated = null;
        UUID afterId = null;
        while (true) {
            Instant ac = afterCreated;
            UUID ai = afterId;
            Order last;
            int[] size = {0};
            try {
                last = readOnly.execute(tx -> {
                    List<Order> chunk = orders.findPage(partnerId, filter.effectiveStatuses(), filter.createdFrom(),
                            filter.createdTo(), ac, ai, Limit.of(CHUNK));
                    if (chunk.isEmpty()) {
                        return null;
                    }
                    size[0] = chunk.size();
                    try {
                        consumer.accept(chunk);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    return chunk.size() < CHUNK ? null : chunk.get(chunk.size() - 1);
                });
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }
            visited += size[0];
            if (size[0] > 0) {
                afterChunk.accept(visited);
            }
            if (last == null) {
                return;
            }
            afterCreated = last.getCreatedAt();
            afterId = last.getPublicId();
        }
    }

    /**
     * @param o order with lines
     * @return one CSV row per order line
     */
    public static List<List<Object>> csvRows(Order o) {
        List<List<Object>> rows = new ArrayList<>();
        String currency = o.getCurrency();
        String total = Money.of(o.getTotalAmount(), currency).amount().toPlainString();
        for (OrderItem i : o.getItems()) {
            rows.add(Arrays.asList(o.getPublicId(), o.getExternalReference(), o.getStatus(), o.getCreatedAt(),
                    currency, CsvWriter.rawNumber(total), i.getLineNo(), i.getProductId(), i.getSku(), i.getName(),
                    i.getQuantity(),
                    CsvWriter.rawNumber(Money.of(i.getUnitAmount(), currency).amount().toPlainString()),
                    CsvWriter.rawNumber(Money.of(i.getLineAmount(), currency).amount().toPlainString())));
        }
        return rows;
    }
}
