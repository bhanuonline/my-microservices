package com.angle.trading.controller;

import com.angle.trading.persistence.LoginAuditEntity;
import com.angle.trading.user.LoginAuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JSON twin of {@link AuditLogController} for the React admin page.
 *
 *   GET /api/admin/audit?username=&success=&since=&page=&size=
 *
 * Admin-only: /api/admin/** requires ROLE_ADMIN (SecurityConfig).
 */
@RestController
@RequestMapping("/api/admin/audit")
@RequiredArgsConstructor
public class AuditLogApiController {

    private final LoginAuditService auditService;

    public record AuditRow(Long id, Instant createdAt, String username, boolean success,
                           String failureReason, String ipAddress, String userAgent, boolean suspicious) {}

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String username,
                                    @RequestParam(required = false) Boolean success,
                                    @RequestParam(required = false) Integer since,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "50") int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(500, Math.max(10, size)));
        // Same rule as the page: "since" wins over the username/status filters.
        Page<LoginAuditEntity> rows = since != null && since > 0
                ? auditService.findSince(Instant.now().minus(Duration.ofHours(since)), pageable)
                : auditService.findFiltered(blankToNull(username), success, pageable);
        Set<String> suspicious = auditService.suspiciousIps();

        List<AuditRow> content = rows.getContent().stream()
                .map(r -> new AuditRow(r.getId(), r.getCreatedAt(), r.getUsername(), r.isSuccess(),
                        r.getFailureReason(), r.getIpAddress(), r.getUserAgent(),
                        r.getIpAddress() != null && suspicious.contains(r.getIpAddress())))
                .toList();
        return Map.of(
                "rows",          content,
                "page",          rows.getNumber(),
                "size",          rows.getSize(),
                "totalPages",    rows.getTotalPages(),
                "totalElements", rows.getTotalElements(),
                "anySuspicious", !suspicious.isEmpty());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
