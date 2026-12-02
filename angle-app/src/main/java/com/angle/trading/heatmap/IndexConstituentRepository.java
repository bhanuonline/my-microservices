package com.angle.trading.heatmap;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface IndexConstituentRepository extends JpaRepository<IndexConstituentEntity, Long> {

    List<IndexConstituentEntity> findByIndexCodeOrderBySymbolAsc(String indexCode);

    long countByIndexCode(String indexCode);

    @Query("SELECT DISTINCT c.symbol FROM IndexConstituentEntity c ORDER BY c.symbol")
    List<String> findDistinctSymbols();

    @Modifying
    @Query("DELETE FROM IndexConstituentEntity c WHERE c.indexCode = :code")
    void deleteByIndexCode(@org.springframework.data.repository.query.Param("code") String code);
}
