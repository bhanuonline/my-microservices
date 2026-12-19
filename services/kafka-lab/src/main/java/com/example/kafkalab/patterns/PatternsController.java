package com.example.kafkalab.patterns;

import java.math.BigDecimal;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Phase 7 endpoints — advanced patterns.
 *
 * <pre>
 * GET    /kafka/patterns/price?sku=ABC&qty=2           request-reply (sku "slow..." → 504)
 * PUT    /kafka/patterns/profiles/{id}  (text body)    compacted topic as a table
 * DELETE /kafka/patterns/profiles/{id}                 tombstone
 * GET    /kafka/patterns/profiles                      materialized table
 * GET    /kafka/patterns/profiles/inspect              what is physically in the log
 * POST   /kafka/patterns/ordering?keys=4&perKey=50&mode=sync|async
 * POST   /kafka/patterns/accounts/{id}/open | /deposit?amount= | /withdraw?amount=
 * GET    /kafka/patterns/accounts/{id}                 read model + write model
 * POST   /kafka/patterns/accounts/projection/rebuild
 * POST   /kafka/patterns/saga/orders?sku=SKU-1&amount=50   (sku "oos-..." → no stock; amount > 1000 → payment fails)
 * GET    /kafka/patterns/saga/orders/{id}
 * </pre>
 */
@RestController
@RequestMapping("/kafka/patterns")
public class PatternsController {

    private final PriceRequestReply price;
    private final ProfileTable profiles;
    private final OrderingLab ordering;
    private final AccountEventSourcing accounts;
    private final ChoreographySaga saga;

    public PatternsController(PriceRequestReply price, ProfileTable profiles, OrderingLab ordering,
                              AccountEventSourcing accounts, ChoreographySaga saga) {
        this.price = price;
        this.profiles = profiles;
        this.ordering = ordering;
        this.accounts = accounts;
        this.saga = saga;
    }

    @GetMapping("/price")
    public PriceRequestReply.Quote price(@RequestParam String sku, @RequestParam(defaultValue = "1") int qty) {
        return price.quote(sku, qty);
    }

    @PutMapping("/profiles/{id}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void putProfile(@PathVariable String id, @RequestBody String profile) {
        profiles.put(id, profile);
    }

    @DeleteMapping("/profiles/{id}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void deleteProfile(@PathVariable String id) {
        profiles.delete(id);
    }

    @GetMapping("/profiles")
    public Map<String, String> profiles() {
        return profiles.table();
    }

    @GetMapping("/profiles/inspect")
    public ProfileTable.Inspection inspect() {
        return profiles.inspect();
    }

    @PostMapping("/ordering")
    public OrderingLab.Result ordering(@RequestParam(defaultValue = "4") int keys,
                                       @RequestParam(defaultValue = "50") int perKey,
                                       @RequestParam(defaultValue = "sync") String mode) throws InterruptedException {
        if (keys < 1 || keys > 20 || perKey < 1 || perKey > 500) {
            throw new IllegalArgumentException("keys 1..20, perKey 1..500");
        }
        return ordering.run(keys, perKey, mode);
    }

    @PostMapping("/accounts/{id}/open")
    public Map<String, String> open(@PathVariable String id) {
        return Map.of("event", accounts.open(id));
    }

    @PostMapping("/accounts/{id}/deposit")
    public Map<String, String> deposit(@PathVariable String id, @RequestParam BigDecimal amount) {
        return Map.of("event", accounts.deposit(id, amount));
    }

    @PostMapping("/accounts/{id}/withdraw")
    public Map<String, String> withdraw(@PathVariable String id, @RequestParam BigDecimal amount) {
        return Map.of("event", accounts.withdraw(id, amount));
    }

    @GetMapping("/accounts/{id}")
    public Map<String, Object> account(@PathVariable String id) {
        AccountEventSourcing.Aggregate write = accounts.writeModel(id);
        if (write == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no account " + id);
        }
        AccountEventSourcing.AccountView read = accounts.readModel(id);
        return Map.of("writeModel", write, "readModel", read == null ? "not projected yet" : read);
    }

    @PostMapping("/accounts/projection/rebuild")
    public Map<String, Object> rebuild() {
        return accounts.rebuildProjection();
    }

    @PostMapping("/saga/orders")
    public Map<String, String> placeOrder(@RequestParam String sku, @RequestParam BigDecimal amount) {
        return Map.of("orderId", saga.placeOrder(sku, amount));
    }

    @GetMapping("/saga/orders/{id}")
    public ChoreographySaga.View sagaOrder(@PathVariable String id) {
        return saga.view(id);
    }
}
