package com.angle.trading.journal;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Manual trade journal — Thymeleaf pages. Logic lives in {@link TradeJournalService}
 * (shared with the React API, {@link TradeJournalApiController}).
 */
@Controller
@RequestMapping("/journal")
@RequiredArgsConstructor
public class TradeJournalController {

    private final TradeJournalService service;

    // ── Dashboard / list ────────────────────────────────────────────────

    @GetMapping
    public String list(@RequestParam(required = false) String outcome,
                       @RequestParam(required = false) String segment,
                       @RequestParam(required = false) String q,
                       Model model) {
        model.addAttribute("trades", service.list(outcome, segment, q));
        model.addAllAttributes(service.stats());
        model.addAttribute("filterOutcome", outcome);
        model.addAttribute("filterSegment", segment);
        model.addAttribute("filterQ",   q);
        return "journal/list";
    }

    // ── New entry form ───────────────────────────────────────────────────

    @GetMapping("/new")
    public String newForm(Model model) {
        model.addAttribute("trade",   new TradeJournalEntity());
        model.addAttribute("editing", false);
        model.addAllAttributes(service.formOptions());
        return "journal/form";
    }

    // ── Save new entry ───────────────────────────────────────────────────

    @PostMapping("/save")
    public String save(@ModelAttribute TradeJournalEntity trade,
                       @RequestParam(name = "indicators", required = false) String[] indicators,
                       RedirectAttributes ra) {
        TradeJournalEntity saved = service.create(trade, indicators);
        ra.addFlashAttribute("flash", "Trade saved successfully.");
        return "redirect:/journal/" + saved.getId();
    }

    // ── Detail view ──────────────────────────────────────────────────────

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        TradeJournalEntity trade = service.get(id);
        model.addAttribute("trade", trade);
        model.addAttribute("indicatorList", TradeJournalService.indicatorList(trade));
        return "journal/detail";
    }

    // ── Edit form ────────────────────────────────────────────────────────

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long id, Model model) {
        TradeJournalEntity trade = service.get(id);
        model.addAttribute("trade",   trade);
        model.addAttribute("editing", true);
        model.addAttribute("selectedIndicators", TradeJournalService.indicatorList(trade));
        model.addAllAttributes(service.formOptions());
        return "journal/form";
    }

    // ── Update existing ──────────────────────────────────────────────────

    @PostMapping("/{id}/update")
    public String update(@PathVariable Long id,
                         @ModelAttribute TradeJournalEntity form,
                         @RequestParam(name = "indicators", required = false) String[] indicators,
                         RedirectAttributes ra) {
        service.update(id, form, indicators);
        ra.addFlashAttribute("flash", "Trade updated.");
        return "redirect:/journal/" + id;
    }

    // ── Delete ───────────────────────────────────────────────────────────

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        service.delete(id);
        ra.addFlashAttribute("flash", "Trade deleted.");
        return "redirect:/journal";
    }
}
