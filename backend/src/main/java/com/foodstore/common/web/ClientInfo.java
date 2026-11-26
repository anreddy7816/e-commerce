package com.foodstore.common.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Client details captured for sessions and audit. The IP is taken from the servlet container, which
 * resolves {@code X-Forwarded-For} only when {@code server.forward-headers-strategy} trusts the proxy.
 */
public record ClientInfo(String ip, String userAgent) {

    public static ClientInfo from(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        if (ua != null && ua.length() > 255) {
            ua = ua.substring(0, 255);
        }
        return new ClientInfo(request.getRemoteAddr(), ua);
    }
}
