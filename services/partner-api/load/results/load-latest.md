## Partner API load test · load · run gateway-1797657186

Duration 60 s · requests 7598 (126/s) · unexpected statuses 0.00 % · checks 100.00 % · dropped iterations 0

| operation | requests | p50 ms | p90 ms | p95 ms | p99 ms | max ms | SLO |
|---|---:|---:|---:|---:|---:|---:|---|
| getProduct | 3611 | 1.54 | 3.05 | 3.96 | 10 | 86 | ✅ |
| placeOrder | 605 | 3.57 | 5.98 | 7.93 | 15 | 45 | ✅ |
| getProductV1 | 283 | 1.77 | 3.72 | 4.88 | 11 | 72 | ✅ |
| listProducts | 1832 | 2.32 | 3.89 | 4.95 | 9.48 | 82 | ✅ |
| patchProduct | 625 | 1.97 | 3.36 | 4.48 | 15 | 32 | ✅ |
| getOrder | 591 | 2.12 | 3.69 | 4.25 | 7.16 | 16 | ✅ |

**All thresholds met.**
