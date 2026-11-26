package com.foodstore.common.security;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Access to the authenticated principal (JWT subject = user id). */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID id() {
        UUID id = idOrNull();
        if (id == null) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED);
        }
        return id;
    }

    public static UUID idOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            return UUID.fromString(jwt.getToken().getSubject());
        }
        return null;
    }

    public static String primaryRoleOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            List<String> roles = jwt.getToken().getClaimAsStringList(JwtClaims.ROLES);
            return roles == null || roles.isEmpty() ? null : roles.get(0);
        }
        return null;
    }
}
