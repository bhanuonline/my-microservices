package com.angle.trading.adx;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface AdxDailyRepository extends JpaRepository<AdxDailyEntity, Long> {

    List<AdxDailyEntity> findBySymbolAndPeriodAndTradeDateBetweenOrderByTradeDateAsc(
            String symbol, int period, LocalDate from, LocalDate to);

    /** Delete before re-insert so a re-save of the same range is idempotent. */
    @Modifying
    @Query("DELETE FROM AdxDailyEntity e WHERE e.symbol = :symbol AND e.period = :period " +
           "AND e.tradeDate BETWEEN :from AND :to")
    void deleteRange(@Param("symbol") String symbol, @Param("period") int period,
                     @Param("from") LocalDate from, @Param("to") LocalDate to);
}
