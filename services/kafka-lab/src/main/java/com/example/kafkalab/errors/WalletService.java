package com.example.kafkalab.errors;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotent consumer, the standard way:
 *
 * <pre>
 * BEGIN
 *   INSERT INTO processed_events (group, event_id)     ← duplicate key? → already done → skip
 *   UPDATE wallet_balance SET balance = balance + ?
 * COMMIT
 * </pre>
 *
 * Both writes are in ONE transaction, so "marked processed" and "effect applied" can never disagree.
 * Kafka delivers at-least-once; this turns it into effectively-once for the business effect.
 *
 * <p>Concurrency: the topic is keyed by accountId, so one account is always handled by one thread.
 */
@Service
public class WalletService {

    public static final String GROUP = "lab-errors-wallet";

    private final JdbcTemplate jdbc;

    public WalletService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true if applied, false if this event was already processed (duplicate). */
    @Transactional
    public boolean credit(String eventId, String accountId, BigDecimal amount) {
        try {
            jdbc.update("INSERT INTO processed_events (consumer_group, event_id) VALUES (?, ?)", GROUP, eventId);
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
        int updated = jdbc.update("UPDATE wallet_balance SET balance = balance + ? WHERE account_id = ?", amount, accountId);
        if (updated == 0) {
            jdbc.update("INSERT INTO wallet_balance (account_id, balance) VALUES (?, ?)", accountId, amount);
        }
        return true;
    }

    public BigDecimal balance(String accountId) {
        List<BigDecimal> b = jdbc.queryForList("SELECT balance FROM wallet_balance WHERE account_id = ?",
                BigDecimal.class, accountId);
        return b.isEmpty() ? BigDecimal.ZERO : b.get(0);
    }

    public List<Map<String, Object>> balances() {
        return jdbc.queryForList("SELECT account_id, balance FROM wallet_balance ORDER BY account_id");
    }

    public long processedCount() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM processed_events WHERE consumer_group = ?", Long.class, GROUP);
        return n == null ? 0 : n;
    }
}
