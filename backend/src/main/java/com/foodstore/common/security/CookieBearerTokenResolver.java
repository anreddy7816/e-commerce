package com.foodstore.common.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.StringUtils;

/**
 * Reads the access token from its HttpOnly cookie. On public endpoints the cookie is ignored, so an expired
 * session never breaks anonymous pages such as the catalog or the login form.
 */
public class CookieBearerTokenResolver implements BearerTokenResolver {

    private final String cookieName;
    private final RequestMatcher ignoredFor;

    public CookieBearerTokenResolver(String cookieName, RequestMatcher ignoredFor) {
        this.cookieName = cookieName;
        this.ignoredFor = ignoredFor;
    }

    @Override
    public String resolve(HttpServletRequest request) {
        if (ignoredFor.matches(request) || request.getCookies() == null) {
            return null;
        }
        for (Cookie c : request.getCookies()) {
            if (cookieName.equals(c.getName()) && StringUtils.hasText(c.getValue())) {
                return c.getValue();
            }
        }
        return null;
    }
}
