package com.angle.trading.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Serves the React app (built into static/app/ by `npm run build` in frontend/).
 *
 * React Router owns every URL under /app, so a browser refresh on
 * /app/dashboard must return index.html rather than 404. Paths containing a
 * dot (/app/assets/index-abc.js) don't match these patterns and fall through
 * to Spring's static resource handler.
 *
 * Same security as any other page: the web chain requires login + 2FA.
 */
@Slf4j
@Controller
public class SpaController {

    @GetMapping({
            "/app",
            "/app/",
            "/app/{a:[^.]*}",
            "/app/{a:[^.]*}/{b:[^.]*}",
            "/app/{a:[^.]*}/{b:[^.]*}/{c:[^.]*}"
    })
    public String index(HttpServletRequest request) {
        log.info("React app served: {} (user={})", request.getRequestURI(),
                request.getUserPrincipal() != null ? request.getUserPrincipal().getName() : "anonymous");
        return "forward:/app/index.html";
    }
}
