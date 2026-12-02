package com.angle.trading.heatmap;

import com.angle.trading.heatmap.HeatmapDtos.IndexDetail;
import com.angle.trading.heatmap.HeatmapDtos.IndexSummary;
import com.angle.trading.heatmap.HeatmapDtos.Overview;
import com.angle.trading.heatmap.HeatmapDtos.Stats;
import com.angle.trading.heatmap.HeatmapDtos.StockRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/** Builds the overview and index-detail responses from stored snapshots (DB reads only). */
@Service
@RequiredArgsConstructor
public class HeatmapQueryService {

    private final MarketIndexRepository indices;
    private final IndexConstituentRepository constituents;
    private final StockDailySnapshotRepository snapshots;
    private final HeatmapSnapshotService snapshotService;

    public Overview overview() {
        List<MarketIndexEntity> all = indices.findAllByOrderByDisplayOrderAscNameAsc();
        Map<String, List<IndexConstituentEntity>> members = new HashMap<>();
        Set<String> symbols = new HashSet<>();
        for (MarketIndexEntity ix : all) {
            List<IndexConstituentEntity> m = constituents.findByIndexCodeOrderBySymbolAsc(ix.getCode());
            members.put(ix.getCode(), m);
            m.forEach(c -> symbols.add(c.getSymbol()));
        }
        Map<String, StockDailySnapshotEntity> snap = latest(symbols);

        List<IndexSummary> summaries = new ArrayList<>();
        for (MarketIndexEntity ix : all) {
            List<StockDailySnapshotEntity> rows = members.get(ix.getCode()).stream()
                    .map(c -> snap.get(c.getSymbol())).filter(Objects::nonNull).toList();
            summaries.add(summarize(ix, members.get(ix.getCode()).size(), rows));
        }

        List<StockDailySnapshotEntity> uniq = new ArrayList<>(snap.values());
        Stats stats = new Stats(symbols.size(), uniq.size(),
                count(uniq, s -> gte(s.getAdx(), 20)),
                count(uniq, s -> above(s.getClose(), s.getEma200())),
                count(uniq, s -> above(s.getClose(), s.getSma200())),
                count(uniq, s -> "BULLISH".equals(SignalEngine.stack(s))));

        return new Overview(asOf(uniq), stats, summaries, snapshotService.status());
    }

    public Optional<IndexDetail> detail(String code) {
        return indices.findByCode(code).map(ix -> {
            List<IndexConstituentEntity> members = constituents.findByIndexCodeOrderBySymbolAsc(code);
            Map<String, StockDailySnapshotEntity> snap =
                    latest(members.stream().map(IndexConstituentEntity::getSymbol).toList());
            List<StockRow> rows = members.stream().map(c -> row(c, snap.get(c.getSymbol()))).toList();
            return new IndexDetail(ix.getCode(), ix.getName(), asOf(new ArrayList<>(snap.values())),
                    members.size(), snap.size(), rows);
        });
    }

    // ─────────────────────────────────────────────────────────────────

    private Map<String, StockDailySnapshotEntity> latest(java.util.Collection<String> symbols) {
        Map<String, StockDailySnapshotEntity> out = new HashMap<>();
        if (symbols.isEmpty()) return out;
        for (StockDailySnapshotEntity s : snapshots.findLatestForSymbols(symbols)) out.put(s.getSymbol(), s);
        return out;
    }

    private static StockRow row(IndexConstituentEntity c, StockDailySnapshotEntity s) {
        if (s == null) {
            return new StockRow(c.getSymbol(), c.getCompanyName(), c.getSector(), false, null,
                    null, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null);
        }
        return new StockRow(c.getSymbol(), c.getCompanyName(), c.getSector(), true, s.getTradeDate(),
                r2(s.getClose()), r2(s.getAdx()), r2(s.getPlusDi()), r2(s.getMinusDi()),
                r2(s.getEma20()), r2(s.getEma50()), r2(s.getEma200()),
                r2(s.getSma200()), s.getSma200Rising(), r2(s.getRsi14()),
                s.getMacdAboveSignal(), s.getSupertrendBuy(), r2(s.getAtr14()),
                r2(s.getVolumeRatio()), r2(s.getHigh52w()), r2(s.getOffHighPct()),
                SignalEngine.stack(s), SignalEngine.shortTerm(s), SignalEngine.longTerm(s));
    }

    private static IndexSummary summarize(MarketIndexEntity ix, int count, List<StockDailySnapshotEntity> rows) {
        int n = rows.size();
        BigDecimal avgAdx = null;
        List<BigDecimal> adx = rows.stream().map(StockDailySnapshotEntity::getAdx).filter(Objects::nonNull).toList();
        if (!adx.isEmpty()) {
            avgAdx = adx.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                    .divide(BigDecimal.valueOf(adx.size()), 1, RoundingMode.HALF_UP);
        }
        int bull = count(rows, s -> gte(s.getAdx(), 20) && diBull(s));
        int bear = count(rows, s -> gte(s.getAdx(), 20) && !diBull(s));
        return new IndexSummary(ix.getCode(), ix.getName(), count, n, avgAdx,
                bull, bear, n - bull - bear,
                pct(count(rows, s -> above(s.getClose(), s.getEma20())), n),
                pct(count(rows, s -> above(s.getClose(), s.getEma50())), n),
                pct(count(rows, s -> above(s.getClose(), s.getEma200())), n),
                pct(count(rows, s -> above(s.getClose(), s.getSma200())), n),
                count(rows, s -> SignalEngine.isBuy(s.getStVerdict())),
                count(rows, s -> SignalEngine.isSell(s.getStVerdict())),
                count(rows, s -> SignalEngine.isBuy(s.getLtVerdict())),
                count(rows, s -> SignalEngine.isSell(s.getLtVerdict())));
    }

    private static LocalDate asOf(List<StockDailySnapshotEntity> rows) {
        return rows.stream().map(StockDailySnapshotEntity::getTradeDate).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
    }

    private static boolean diBull(StockDailySnapshotEntity s) {
        return s.getPlusDi() != null && s.getMinusDi() != null && s.getPlusDi().compareTo(s.getMinusDi()) >= 0;
    }

    private static boolean gte(BigDecimal v, int x) {
        return v != null && v.compareTo(BigDecimal.valueOf(x)) >= 0;
    }

    private static boolean above(BigDecimal a, BigDecimal b) {
        return a != null && b != null && a.compareTo(b) > 0;
    }

    private static int count(List<StockDailySnapshotEntity> rows, Predicate<StockDailySnapshotEntity> p) {
        return (int) rows.stream().filter(p).count();
    }

    private static int pct(int part, int whole) {
        return whole == 0 ? 0 : Math.round(part * 100f / whole);
    }

    private static BigDecimal r2(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
    }
}
