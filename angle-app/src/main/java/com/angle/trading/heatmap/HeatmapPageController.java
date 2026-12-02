package com.angle.trading.heatmap;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Heatmap pages; data is loaded client-side from /api/heatmap. */
@Controller
public class HeatmapPageController {

    @GetMapping("/heatmap")
    public String overview() {
        return "heatmap/index";
    }

    @GetMapping("/heatmap/{code}")
    public String detail(@PathVariable String code, Model model) {
        model.addAttribute("indexCode", code.toUpperCase().replaceAll("[^A-Z0-9_]", ""));
        return "heatmap/detail";
    }
}
