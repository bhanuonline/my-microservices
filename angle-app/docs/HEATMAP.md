# Index Heatmap

Pages: **`/heatmap`** (all indices) → **`/heatmap/{code}`** (e.g. `/heatmap/NIFTY50`). Sidebar → *Index Heatmap*.

Daily timeframe. Per company: ADX(14), +DI/−DI, EMA 20/50/200, 200 DMA (SMA 200) and its slope,
RSI(14), MACD(12,26,9) vs signal, Supertrend(10,3), ATR(14), volume vs 20-day average, 52-week high,
plus rule-based short-term and long-term Buy/Hold/Sell scores (`SignalEngine`).

## How data flows

```
candle_history (daily candles, cached)  ──►  HeatmapSnapshotJob 15:50 IST Mon–Fri
                                              └─ HeatmapSnapshotService: one symbol at a time
                                                 → stock_daily_snapshot (one row per symbol per day)
/api/heatmap/*  ── DB reads only ──►  pages (filters run in the browser)
```

Angel's candle API is rate-limited (2 req/s), so nothing is computed when a page opens.
"Refresh" on the overview starts a run immediately and shows progress.

## API

| Method | Path | Notes |
|---|---|---|
| GET | `/api/heatmap/indices` | overview: per-index breadth + market stats + last run status |
| GET | `/api/heatmap/indices/{code}` | per-company rows with both signals (reasons + trade plan) |
| POST | `/api/heatmap/refresh` | start a snapshot run (202), or 409 if one is running |
| GET | `/api/heatmap/status` | run progress, failed symbols |
| POST | `/api/heatmap/indices/{code}/constituents` | **admin**: multipart `file` = NSE CSV, optional `name`, `order` |

The 30-session ADX line in the detail panel uses `/api/stocks/indicators/adx-series`.

## Index membership

Seeded on first startup from `src/main/resources/heatmap/indices.csv` (Nifty 50, Nifty Bank, Nifty IT).
An index already in the DB is never overwritten by the seed. To update members or add an index, download
NSE's list (e.g. `ind_nifty50list.csv` from niftyindices.com) and upload it:

```bash
curl -u admin:*** -F file=@ind_niftyautolist.csv -F name="Nifty Auto" -F order=60 \
     http://localhost:9010/api/heatmap/indices/NIFTYAUTO/constituents
```

Symbols are matched to the instrument master as `{SYMBOL}-EQ`; any that don't match are listed as failed
after a run and show as "No data" tiles.

## Config

```properties
heatmap.enabled=true                      # scheduled run on/off (Refresh still works)
heatmap.snapshot-cron=0 50 15 * * MON-FRI # after the 15:40 candle job
heatmap.lookback-days=450                 # enough for 200-day values + slope + 52-week high
heatmap.seed-on-startup=true
```

Tables (`market_index`, `index_constituent`, `stock_daily_snapshot`) are created by `ddl-auto=update`.

Signals are a rule-based screen, not investment advice.
