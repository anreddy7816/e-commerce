package com.foodstore.common.security;

import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Writes auth cookies. Access tokens are scoped to {@code /api}; refresh tokens only to the refresh/logout
 * endpoints, so they are not sent with ordinary API calls. All are HttpOnly and SameSite=Lax.
 */
@Component
public class AuthCookies {

    public enum Audience {
        CUSTOMER("fs_at", "fs_rt", "/api/v1/auth"),
        ADMIN("fs_adm_at", "fs_adm_rt", "/api/v1/admin/auth");

        public final String accessCookie;
        public final String refreshCookie;
        public final String refreshPath;

        Audience(String accessCookie, String refreshCookie, String refreshPath) {
            this.accessCookie = accessCookie;
            this.refreshCookie = refreshCookie;
            this.refreshPath = refreshPath;
        }
    }

    private static final String ACCESS_PATH = "/api";

    private final SecurityProperties props;

    public AuthCookies(SecurityProperties props) {
        this.props = props;
    }

    public void write(HttpServletResponse response, Audience audience, String accessToken, String refreshToken,
                      Duration refreshTtl) {
        add(response, cookie(audience.accessCookie, accessToken, ACCESS_PATH, props.accessTokenTtl()));
        add(response, cookie(audience.refreshCookie, refreshToken, audience.refreshPath, refreshTtl));
    }

    public void clear(HttpServletResponse response, Audience audience) {
        add(response, cookie(audience.accessCookie, "", ACCESS_PATH, Duration.ZERO));
        add(response, cookie(audience.refreshCookie, "", audience.refreshPath, Duration.ZERO));
    }

    private ResponseCookie cookie(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(props.cookieSecure())
                .sameSite("Lax")
                .path(path)
                .maxAge(maxAge)
                .build();
    }

    private static void add(HttpServletResponse response, ResponseCookie cookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
