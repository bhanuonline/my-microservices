package com.angle.trading.controller;

import com.angle.trading.config.GlobalMarketsProperties;
import com.angle.trading.markets.GlobalMarketService;
import com.angle.trading.markets.MarketQuote;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.Map;

/**
 * Global Markets dashboard page + JSON API.
 *
 *   GET  /markets                        → HTML page with card grid
 *   GET  /api/markets/quotes             → JSON list of all quotes
 *   GET  /api/markets/overview           → JSON for the React page (quotes + impact + settings)
 *   POST /api/markets/refresh            → force re-fetch now (bypasses schedule)
 */
@Controller
@RequiredArgsConstructor
public class MarketsController {

    private final GlobalMarketService marketService;
    private final GlobalMarketsProperties props;

    @GetMapping("/markets")
    public String page(Model model) {
        List<MarketQuote> quotes = marketService.allQuotes();
        model.addAttribute("quotes",         quotes);
        model.addAttribute("impact",         marketService.impactAnalysis());
        model.addAttribute("refreshSeconds", props.getPageRefreshSeconds());
        model.addAttribute("enabled",        props.isEnabled());
        model.addAttribute("refreshMinutes", props.getRefreshMinutes());
        return "markets/index";
    }

    /** Everything the page shows, for the React version. */
    @GetMapping("/api/markets/overview")
    @ResponseBody
    public Map<String, Object> overview() {
        return Map.of(
                "quotes",         marketService.allQuotes(),
                "impact",         String.valueOf(marketService.impactAnalysis()),
                "refreshSeconds", props.getPageRefreshSeconds(),
                "refreshMinutes", props.getRefreshMinutes(),
                "enabled",        props.isEnabled());
    }

    @GetMapping("/api/markets/quotes")
    @ResponseBody
    public List<MarketQuote> quotes() {
        return marketService.allQuotes();
    }

    @PostMapping("/api/markets/refresh")
    @ResponseBody
    public Map<String, Object> refresh() {
        int n = marketService.refreshAll();
        return Map.of("ok", true, "refreshed", n);
    }
}
