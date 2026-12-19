package com.angle.trading.controller;

import com.angle.trading.config.NewsFeedProperties;
import com.angle.trading.news.NewsHeadlineService;
import com.angle.trading.persistence.NewsHeadlineEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;
import java.util.Map;

/**
 * News headlines page + REST API.
 *
 *   GET  /news                          → HTML feed page
 *   GET  /api/news/headlines            → JSON list
 *   GET  /api/news/overview             → JSON for the React page (list + counts + sources)
 *   POST /api/news/refresh              → force fetch now
 *   POST /api/news/tag                  → force AI-tagging pass
 */
@Controller
@RequiredArgsConstructor
public class NewsHeadlineController {

    private final NewsHeadlineService service;
    private final NewsFeedProperties  props;

    @GetMapping("/news")
    public String page(
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String sentiment,
            @RequestParam(required = false) String sector,
            @RequestParam(defaultValue = "24") int hours,
            @RequestParam(defaultValue = "100") int limit,
            Model model) {

        model.addAllAttributes(overview(source, sentiment, sector, hours, limit));
        model.addAttribute("selSource",      source == null ? "" : source);
        model.addAttribute("selSentiment",   sentiment == null ? "" : sentiment);
        model.addAttribute("selSector",      sector == null ? "" : sector);
        model.addAttribute("selHours",       hours);
        return "news/headlines";
    }

    /** Filtered headlines + sentiment counts + filter options. Shared by the page and the React API. */
    @GetMapping("/api/news/overview")
    @ResponseBody
    public Map<String, Object> overview(
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String sentiment,
            @RequestParam(required = false) String sector,
            @RequestParam(defaultValue = "24") int hours,
            @RequestParam(defaultValue = "100") int limit) {
        List<NewsHeadlineEntity> headlines = service.findRecent(hours, source, sentiment, sector, limit);
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("headlines",      headlines);
        m.put("total24h",       service.countLast24h());
        m.put("bullish",        headlines.stream().filter(h -> "BULLISH".equals(h.getSentiment())).count());
        m.put("bearish",        headlines.stream().filter(h -> "BEARISH".equals(h.getSentiment())).count());
        m.put("neutral",        headlines.stream().filter(h -> "NEUTRAL".equals(h.getSentiment())).count());
        // Plain maps, not the @ConfigurationProperties objects (proxy-safe JSON).
        m.put("sources",        props.getSources().stream()
                .map(s -> Map.of("name", String.valueOf(s.getName()))).toList());
        m.put("refreshSeconds", props.getPageRefreshSeconds());
        m.put("enabled",        props.isEnabled());
        return m;
    }

    @GetMapping("/api/news/headlines")
    @ResponseBody
    public List<NewsHeadlineEntity> apiHeadlines(
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String sentiment,
            @RequestParam(required = false) String sector,
            @RequestParam(defaultValue = "24") int hours,
            @RequestParam(defaultValue = "100") int limit) {
        return service.findRecent(hours, source, sentiment, sector, limit);
    }

    @PostMapping("/api/news/refresh")
    @ResponseBody
    public Map<String, Object> refresh() {
        int fetched = service.refreshAll();
        int tagged  = service.tagUntagged();
        return Map.of("ok", true, "inserted", fetched, "tagged", tagged);
    }

    @PostMapping("/api/news/tag")
    @ResponseBody
    public Map<String, Object> tag() {
        int n = service.tagUntagged();
        return Map.of("ok", true, "tagged", n);
    }
}
