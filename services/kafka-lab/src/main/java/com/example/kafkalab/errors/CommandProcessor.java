package com.example.kafkalab.errors;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.example.kafkalab.errors.ProcessingExceptions.FatalProcessingException;
import com.example.kafkalab.errors.ProcessingExceptions.TransientProcessingException;

/** The "business logic" both retry flows run. Counts attempts per (flow, command id). */
@Component
public class CommandProcessor {

    private static final Logger log = LoggerFactory.getLogger(CommandProcessor.class);

    private final ErrorLog errorLog;
    private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
    /** Simulates a code bug that makes ALWAYS commands fail until someone deploys a fix. */
    private final AtomicBoolean bugFixed = new AtomicBoolean(false);

    public CommandProcessor(ErrorLog errorLog) {
        this.errorLog = errorLog;
    }

    public void process(String flow, String topic, String value) {
        Command cmd = Command.parse(value);
        int attempt = attempts.computeIfAbsent(flow + "/" + cmd.id(), k -> new AtomicInteger()).incrementAndGet();
        try {
            switch (cmd.behavior()) {
                case OK -> { }
                case TRANSIENT -> {
                    if (attempt <= cmd.failTimes()) {
                        throw new TransientProcessingException("downstream timeout (attempt " + attempt + "/" + cmd.failTimes() + " planned failures)");
                    }
                }
                case ALWAYS -> {
                    if (!bugFixed.get()) {
                        throw new TransientProcessingException("bug: NullPointer in pricing (not fixed yet)");
                    }
                }
                case FATAL -> throw new FatalProcessingException("validation failed: amount must be > 0");
            }
        } catch (RuntimeException e) {
            log.info("[{}] {} attempt {} on {} FAILED: {}", flow, cmd.id(), attempt, topic, e.getMessage());
            errorLog.event(flow, cmd.id(), "ATTEMPT_FAILED", topic, attempt, e.getClass().getSimpleName() + ": " + e.getMessage());
            throw e;
        }
        log.info("[{}] {} attempt {} on {} OK", flow, cmd.id(), attempt, topic);
        errorLog.event(flow, cmd.id(), "SUCCEEDED", topic, attempt, cmd.behavior().name());
    }

    public boolean isBugFixed() {
        return bugFixed.get();
    }

    public void setBugFixed(boolean fixed) {
        bugFixed.set(fixed);
    }
}
