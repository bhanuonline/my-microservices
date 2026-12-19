package com.example.partnerapi.webhook;

import com.example.partnerapi.config.PartnerApiProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Protects against <b>SSRF</b> (OWASP API7): a webhook URL is an instruction for <i>our</i>
 * server to call an address chosen by the partner. Without checks, a partner could register
 * {@code http://169.254.169.254/latest/meta-data/} (cloud credentials), {@code http://localhost:8110/internal/...}
 * or any intranet host, and read the answers through the delivery log.
 *
 * <p>Rules: {@code https} only; no user-info; every address the host resolves to must be public
 * (not loopback, private, link-local, CGNAT, unique-local, multicast or unspecified). The check
 * runs at registration <i>and before every delivery</i>, which catches a DNS record changed
 * later to an internal IP. A narrow time-of-check/time-of-use gap remains (the HTTP client
 * resolves again). Production setups close it by sending webhooks through an egress proxy that
 * enforces the same rules. Redirects are never followed (see the dispatcher).
 *
 * <p>{@code allowPrivateTargets} (dev / tests only) also permits plain {@code http}.
 */
@Component
public class UrlGuard {

    private final boolean allowPrivate;

    /** @param properties dev switch */
    @Autowired
    public UrlGuard(PartnerApiProperties properties) {
        this(properties.webhooks().allowPrivateTargets());
    }

    /** @param allowPrivate permit http and private addresses */
    public UrlGuard(boolean allowPrivate) {
        this.allowPrivate = allowPrivate;
    }

    /**
     * @param url candidate
     * @return {@code null} if acceptable, otherwise a client-safe reason
     */
    public String check(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return "is not a valid URL";
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !(allowPrivate && scheme.equals("http"))) {
            return "must use https";
        }
        if (uri.getRawUserInfo() != null) {
            return "must not contain credentials";
        }
        if (uri.getRawFragment() != null) {
            return "must not contain a fragment";
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return "must have a host";
        }
        if (allowPrivate) {
            return null;
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            return "host does not resolve";
        }
        for (InetAddress a : addresses) {
            if (!isPublic(a)) {
                return "must not point to a private, loopback or link-local address";
            }
        }
        return null;
    }

    static boolean isPublic(InetAddress a) {
        if (a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return !(first == 0                                     // "this network"
                    || (first == 100 && second >= 64 && second <= 127)   // CGNAT 100.64/10
                    || (first == 192 && second == 0 && (b[2] & 0xff) == 0)   // IETF 192.0.0/24
                    || first >= 240);                                // reserved / broadcast
        }
        if (a instanceof Inet6Address) {
            int first = b[0] & 0xff;
            if ((first & 0xfe) == 0xfc) {                           // unique-local fc00::/7
                return false;
            }
            boolean v4Mapped = true;                                // ::ffff:a.b.c.d → check the IPv4
            for (int i = 0; i < 10; i++) {
                v4Mapped &= b[i] == 0;
            }
            if (v4Mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
                try {
                    return isPublic(InetAddress.getByAddress(new byte[]{b[12], b[13], b[14], b[15]}));
                } catch (UnknownHostException e) {
                    return false;
                }
            }
        }
        return true;
    }
}
