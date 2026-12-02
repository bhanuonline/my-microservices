package com.angle.trading.heatmap;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Index membership: seeding from classpath and importing NSE constituent CSVs.
 *
 * CSV format is NSE's own download (e.g. ind_nifty50list.csv from niftyindices.com):
 *   Company Name,Industry,Symbol,Series,ISIN Code
 * Only the Symbol column is required; columns are matched by header name.
 *
 * Seed list: classpath:heatmap/indices.csv  →  code,name,order,file
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IndexConstituentService {

    private final MarketIndexRepository indices;
    private final IndexConstituentRepository constituents;
    private final HeatmapProperties props;

    /** Seed any index from indices.csv that isn't in the DB yet. Never overwrites an existing index. */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional   // seed() calls importCsv() on this same bean, so its own @Transactional proxy is bypassed
    public void seed() {
        if (!props.isSeedOnStartup()) return;
        try (InputStream in = new ClassPathResource("heatmap/indices.csv").getInputStream()) {
            for (String[] row : readCsv(in)) {
                if (row.length < 4 || row[0].equalsIgnoreCase("code")) continue;
                String code = row[0].trim(), name = row[1].trim(), file = row[3].trim();
                int order = Integer.parseInt(row[2].trim());
                if (indices.findByCode(code).isPresent()) continue;
                try (InputStream cin = new ClassPathResource("heatmap/" + file).getInputStream()) {
                    int count = importCsv(code, name, order, cin);
                    log.info("Heatmap: seeded index {} with {} constituents", code, count);
                }
            }
        } catch (Exception e) {
            log.warn("Heatmap: index seeding skipped: {}", e.getMessage());
        }
    }

    /**
     * Create or replace an index's constituents from an NSE-format CSV.
     * @return number of constituents saved
     */
    @Transactional
    public int importCsv(String code, String name, Integer order, InputStream csv) throws IOException {
        List<String[]> rows = readCsv(csv);
        if (rows.isEmpty()) throw new IllegalArgumentException("CSV is empty");

        Map<String, Integer> col = new LinkedHashMap<>();
        String[] header = rows.get(0);
        for (int i = 0; i < header.length; i++) col.put(header[i].trim().toLowerCase(Locale.ROOT), i);
        Integer symCol = col.get("symbol");
        if (symCol == null) throw new IllegalArgumentException("CSV needs a 'Symbol' column");
        Integer nameCol = col.get("company name"), sectorCol = col.get("industry");
        Integer seriesCol = col.get("series");

        List<IndexConstituentEntity> list = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int r = 1; r < rows.size(); r++) {
            String[] row = rows.get(r);
            String sym = cell(row, symCol);
            if (sym == null || sym.isBlank() || !seen.add(sym)) continue;
            String series = cell(row, seriesCol);
            if (series != null && !series.isBlank() && !series.equalsIgnoreCase("EQ")) continue;
            IndexConstituentEntity e = new IndexConstituentEntity();
            e.setIndexCode(code);
            e.setSymbol(sym.trim().toUpperCase(Locale.ROOT));
            e.setCompanyName(cell(row, nameCol));
            e.setSector(cell(row, sectorCol));
            list.add(e);
        }
        if (list.isEmpty()) throw new IllegalArgumentException("No constituents found in CSV");

        MarketIndexEntity idx = indices.findByCode(code).orElseGet(MarketIndexEntity::new);
        idx.setCode(code);
        if (name != null && !name.isBlank()) idx.setName(name);
        if (idx.getName() == null) idx.setName(code);
        if (order != null) idx.setDisplayOrder(order);
        indices.save(idx);

        constituents.deleteByIndexCode(code);
        constituents.flush();
        constituents.saveAll(list);
        return list.size();
    }

    private static String cell(String[] row, Integer i) {
        if (i == null || i >= row.length) return null;
        String v = row[i].trim();
        return v.isEmpty() ? null : v;
    }

    /** Minimal CSV reader: commas, optional double quotes, "" escapes. */
    static List<String[]> readCsv(InputStream in) throws IOException {
        List<String[]> out = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("﻿")) line = line.substring(1);
                if (line.isBlank() || line.startsWith("#")) continue;
                List<String> cells = new ArrayList<>();
                StringBuilder cur = new StringBuilder();
                boolean q = false;
                for (int i = 0; i < line.length(); i++) {
                    char ch = line.charAt(i);
                    if (q) {
                        if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                        else if (ch == '"') q = false;
                        else cur.append(ch);
                    } else if (ch == '"') q = true;
                    else if (ch == ',') { cells.add(cur.toString()); cur.setLength(0); }
                    else cur.append(ch);
                }
                cells.add(cur.toString());
                out.add(cells.toArray(new String[0]));
            }
        }
        return out;
    }
}
