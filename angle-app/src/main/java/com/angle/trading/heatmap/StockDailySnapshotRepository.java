package com.angle.trading.heatmap;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockDailySnapshotRepository extends JpaRepository<StockDailySnapshotEntity, Long> {

    Optional<StockDailySnapshotEntity> findBySymbolAndTradeDate(String symbol, java.time.LocalDate tradeDate);

    /** Latest snapshot per symbol, for the given symbols. */
    @Query("SELECT s FROM StockDailySnapshotEntity s WHERE s.symbol IN :symbols AND s.tradeDate = " +
           "(SELECT MAX(s2.tradeDate) FROM StockDailySnapshotEntity s2 WHERE s2.symbol = s.symbol)")
    List<StockDailySnapshotEntity> findLatestForSymbols(@Param("symbols") Collection<String> symbols);
}
