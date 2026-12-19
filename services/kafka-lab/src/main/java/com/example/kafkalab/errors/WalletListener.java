package com.example.kafkalab.errors;

import java.math.BigDecimal;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Wallet credits: {@code eventId|accountId|amount|crash}.
 *
 * <p>{@code crash=true} simulates the classic at-least-once window: the DB transaction COMMITTED, then
 * the app "crashed" before the Kafka offset was committed → the record is delivered again. The
 * second delivery hits the duplicate key and is skipped, so the balance is still correct.
 */
@Component
public class WalletListener {

    private static final Logger log = LoggerFactory.getLogger(WalletListener.class);

    private final WalletService wallet;
    private final Set<String> crashedOnce = ConcurrentHashMap.newKeySet();
    private final LongAdder applied = new LongAdder();
    private final LongAdder duplicates = new LongAdder();

    public WalletListener(WalletService wallet) {
        this.wallet = wallet;
    }

    @KafkaListener(
            id = "errors-wallet",
            groupId = WalletService.GROUP,
            topics = "${kafka-lab.topics.errors-wallet.name}",
            containerFactory = "walletFactory")
    public void onCredit(ConsumerRecord<String, String> record) {
        String[] p = record.value().split("\\|");
        String eventId = p[0];
        boolean crash = p.length > 3 && Boolean.parseBoolean(p[3]);

        if (wallet.credit(eventId, p[1], new BigDecimal(p[2]))) {
            applied.increment();
            log.info("wallet: applied {} {}+{}", eventId, p[1], p[2]);
        } else {
            duplicates.increment();
            log.info("wallet: DUPLICATE {} skipped", eventId);
        }

        if (crash && crashedOnce.add(eventId)) {
            // DB already committed; offset not yet → the error handler re-delivers this record.
            throw new IllegalStateException("simulated crash after DB commit, before offset commit");
        }
    }

    public Stats stats() {
        return new Stats(applied.sum(), duplicates.sum(), wallet.processedCount());
    }

    public record Stats(long applied, long duplicatesSkipped, long processedEventsRows) {
    }
}
