## Partner API load test · stress · run 1797653657269

Duration 360 s · requests 551872 (1533/s) · unexpected statuses 0.00 % · checks 100.00 % · dropped iterations 474

| operation | requests | p50 ms | p90 ms | p95 ms | p99 ms | max ms | SLO |
|---|---:|---:|---:|---:|---:|---:|---|
| placeOrder | 44117 | 1.08 | 2.22 | 3.15 | 40 | 368 | ✅ |
| getProduct | 264625 | 0.42 | 0.74 | 1.17 | 33 | 350 | ✅ |
| getOrder | 43947 | 0.54 | 1.04 | 1.55 | 32 | 326 | ✅ |
| getProductV1 | 22154 | 0.44 | 0.80 | 1.22 | 31 | 210 | ✅ |
| listProducts | 132156 | 0.90 | 1.53 | 2.16 | 34 | 344 | ✅ |
| patchProduct | 44822 | 0.57 | 1.10 | 1.62 | 31 | 233 | ✅ |

Counters: patch_conflicts=481

**Thresholds broken:** `dropped_iterations` count<10
