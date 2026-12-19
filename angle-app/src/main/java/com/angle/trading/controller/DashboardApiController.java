package com.angle.trading.controller;

import com.angle.trading.config.BacktestCardProperties;
import com.angle.trading.config.BiasProperties;
import com.angle.trading.dashboard.DashboardStatusService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * JSON twin of {@link DashboardController} for the React UI.
 *
 * Same snapshot, but the two live config objects (instruments, backtestCard)
 * are flattened into plain maps so Jackson never touches a @RefreshScope proxy.
 */
@Slf4j
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardApiController {

    private final DashboardStatusService statusService;

    @GetMapping("/summary")
    public Map<String, Object> summary(Authentication authentication) {
        // DEBUG, not INFO: the React page polls this every 30 s.
        log.debug("API dashboard summary for '{}'", authentication != null ? authentication.getName() : "anonymous");
        Map<String, Object> s = statusService.snapshot();

        @SuppressWarnings("unchecked")
        List<BiasProperties.Instrument> instruments = (List<BiasProperties.Instrument>) s.get("instruments");
        s.put("instruments", instruments.stream().map(i -> Map.of(
                "symbol",           String.valueOf(i.getSymbol()),
                "symbolToken",      String.valueOf(i.getSymbolToken()),
                "exchange",         String.valueOf(i.getExchange()),
                "intradayInterval", String.valueOf(i.getIntradayInterval()))).toList());

        BacktestCardProperties bt = (BacktestCardProperties) s.get("backtestCard");
        s.put("backtestCard", Map.of(
                "enabled",     bt.isEnabled(),
                "lookBackMin", bt.getLookBackMin(),
                "lookBackMax", bt.getLookBackMax(),
                "defaultDays", bt.getDefaultDays()));

        s.put("user", authentication != null ? authentication.getName() : "anonymous");
        s.put("generatedAt", LocalDateTime.now().withNano(0));
        return s;
    }
}
