package com.angle.trading.heatmap;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MarketIndexRepository extends JpaRepository<MarketIndexEntity, Long> {
    Optional<MarketIndexEntity> findByCode(String code);
    List<MarketIndexEntity> findAllByOrderByDisplayOrderAscNameAsc();
}
