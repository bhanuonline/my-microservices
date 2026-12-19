## Partner API load test · soak · run 1797654184613

Duration 301 s · requests 18812 (63/s) · unexpected statuses 0.00 % · checks 100.00 % · dropped iterations 0

| operation | requests | p50 ms | p90 ms | p95 ms | p99 ms | max ms | SLO |
|---|---:|---:|---:|---:|---:|---:|---|
| getProductV1 | 724 | 1.80 | 3.06 | 3.42 | 5.24 | 17 | ✅ |
| patchProduct | 1523 | 2.28 | 4.25 | 5.08 | 7.67 | 34 | ✅ |
| listProducts | 4464 | 2.49 | 4.45 | 5.15 | 8.21 | 42 | ✅ |
| getOrder | 1477 | 2.35 | 4.00 | 4.60 | 6.71 | 24 | ✅ |
| getProduct | 9059 | 1.69 | 2.95 | 3.45 | 5.41 | 39 | ✅ |
| placeOrder | 1514 | 5.11 | 8.18 | 9.69 | 15 | 55 | ✅ |

**All thresholds met.**
