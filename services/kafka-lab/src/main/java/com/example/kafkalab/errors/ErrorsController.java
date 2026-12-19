package com.example.kafkalab.errors;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.example.kafkalab.config.KafkaLabProperties;

/**
 * Phase 5 endpoints — error handling.
 *
 * <pre>
 * POST /kafka/errors/{blocking|nonblocking}/send   {"commands":["OK","TRANSIENT:2","FATAL","ALWAYS"],"key":"k1"}
 * GET  /kafka/errors/log[?commandId=..]             DELETE /kafka/errors/log
 * GET  /kafka/errors/dlt                            DLT records + their kafka_dlt-* headers
 * POST /kafka/errors/bug?fixed=true                 "deploy the fix" for ALWAYS commands
 * POST /kafka/errors/dlt/replay?source=blocking|nonblocking
 * POST /kafka/errors/wallet/credit                  {"accountId":"acc-1","amount":50,"copies":3,"crashAfterCommit":false}
 * GET  /kafka/errors/wallet
 * </pre>
 */
@RestController
@RequestMapping("/kafka/errors")
public class ErrorsController {

    private final KafkaTemplate<String, String> template;
    private final KafkaLabProperties props;
    private final ErrorLog errorLog;
    private final CommandProcessor processor;
    private final DltReplayer replayer;
    private final WalletService wallet;
    private final WalletListener walletListener;

    public ErrorsController(KafkaTemplate<String, String> template, KafkaLabProperties props, ErrorLog errorLog,
                            CommandProcessor processor, DltReplayer replayer, WalletService wallet,
                            WalletListener walletListener) {
        this.template = template;
        this.props = props;
        this.errorLog = errorLog;
        this.processor = processor;
        this.replayer = replayer;
        this.wallet = wallet;
        this.walletListener = walletListener;
    }

    /** Commands are sent in order with the same key → same partition, so ordering effects are visible. */
    @PostMapping("/{flow}/send")
    public List<Map<String, String>> send(@PathVariable String flow, @Valid @RequestBody SendRequest req) {
        String topic = switch (flow) {
            case "blocking" -> props.topics().errorsBlocking().name();
            case "nonblocking" -> props.topics().errorsNonblocking().name();
            default -> throw new IllegalArgumentException("flow must be blocking | nonblocking");
        };
        String key = req.key() == null || req.key().isBlank() ? "key-" + UUID.randomUUID().toString().substring(0, 6) : req.key();
        List<Map<String, String>> out = new ArrayList<>();
        for (String spec : req.commands()) {
            Command c = Command.fromSpec(spec);
            template.send(topic, key, c.wire()).join();
            out.add(Map.of("commandId", c.id(), "value", c.wire(), "key", key));
        }
        return out;
    }

    @GetMapping("/log")
    public List<ErrorLog.Event> log(@RequestParam(required = false) String commandId) {
        return errorLog.events(commandId);
    }

    @DeleteMapping("/log")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear() {
        errorLog.clear();
    }

    @GetMapping("/dlt")
    public List<ErrorLog.DltRecord> dlt() {
        return errorLog.dltRecords();
    }

    @GetMapping("/bug")
    public Map<String, Boolean> bug() {
        return Map.of("fixed", processor.isBugFixed());
    }

    @PostMapping("/bug")
    public Map<String, Boolean> bug(@RequestParam boolean fixed) {
        processor.setBugFixed(fixed);
        return Map.of("fixed", fixed);
    }

    @PostMapping("/dlt/replay")
    public DltReplayer.Result replay(@RequestParam String source) {
        return replayer.replay(source);
    }

    /** Sends the SAME event {@code copies} times (a duplicate-producing upstream). */
    @PostMapping("/wallet/credit")
    public Map<String, Object> credit(@Valid @RequestBody CreditRequest req) {
        String eventId = req.eventId() == null || req.eventId().isBlank()
                ? "evt-" + UUID.randomUUID().toString().substring(0, 8) : req.eventId();
        int copies = req.copies() == null ? 1 : Math.max(1, Math.min(req.copies(), 20));
        String value = eventId + "|" + req.accountId() + "|" + req.amount().toPlainString() + "|"
                + Boolean.TRUE.equals(req.crashAfterCommit());
        List<CompletableFuture<?>> futures = new ArrayList<>();
        for (int i = 0; i < copies; i++) {
            futures.add(template.send(props.topics().errorsWallet().name(), req.accountId(), value));
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        return Map.of("eventId", eventId, "copiesSent", copies);
    }

    @GetMapping("/wallet")
    public Map<String, Object> wallet() {
        return Map.of("balances", wallet.balances(), "stats", walletListener.stats());
    }

    @io.swagger.v3.oas.annotations.media.Schema(name = "CommandsRequest")   // unique OpenAPI name (simple names clash across packages)
    public record SendRequest(@NotEmpty List<String> commands, String key) {
    }

    public record CreditRequest(String eventId, @NotBlank String accountId, @NotNull @Positive BigDecimal amount,
                                Integer copies, Boolean crashAfterCommit) {
    }
}
