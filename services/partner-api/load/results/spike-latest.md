## Partner API load test · spike · run 1797653803552

Duration 140 s · requests 42525 (304/s) · unexpected statuses 0.00 % · checks 100.00 % · dropped iterations 0

| operation | requests | p50 ms | p90 ms | p95 ms | p99 ms | max ms | SLO |
|---|---:|---:|---:|---:|---:|---:|---|
| placeOrder | 3342 | 2.07 | 4.66 | 5.16 | 6.43 | 17 | ✅ |
| patchProduct | 3385 | 1.03 | 2.30 | 2.56 | 3.87 | 15 | ✅ |
| listProducts | 10170 | 1.45 | 3.23 | 3.68 | 4.54 | 12 | ✅ |
| getOrder | 3426 | 0.99 | 2.23 | 2.58 | 3.39 | 13 | ✅ |
| getProductV1 | 1697 | 0.76 | 1.70 | 1.96 | 2.84 | 14 | ✅ |
| getProduct | 20454 | 0.72 | 1.64 | 1.93 | 2.79 | 20 | ✅ |

**All thresholds met.**
