package com.foodstore.auth.api;

import com.foodstore.auth.api.AuthDtos.AdminUserResponse;
import com.foodstore.auth.api.AuthDtos.LoginRequest;
import com.foodstore.auth.application.AuthResult;
import com.foodstore.auth.application.AuthService;
import com.foodstore.auth.application.UserQueryService;
import com.foodstore.auth.domain.RefreshToken;
import com.foodstore.common.security.AuthCookies;
import com.foodstore.common.security.CurrentUser;
import com.foodstore.common.web.ClientInfo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Staff sign-in for the admin portal. Tokens carry the {@code admin} audience and separate cookies. */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin auth", description = "Staff sign-in for the admin portal")
public class AdminAuthController {

    private static final AuthCookies.Audience AUD = AuthCookies.Audience.ADMIN;

    private final AuthService authService;
    private final UserQueryService userQueryService;
    private final AuthCookies cookies;

    public AdminAuthController(AuthService authService, UserQueryService userQueryService, AuthCookies cookies) {
        this.authService = authService;
        this.userQueryService = userQueryService;
        this.cookies = cookies;
    }

    @PostMapping("/auth/login")
    @Operation(summary = "Staff sign-in with email and password")
    public AdminUserResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
                                   HttpServletResponse response) {
        AuthResult result = authService.login(body.identifier(), body.password(), RefreshToken.Audience.ADMIN,
                ClientInfo.from(request));
        return signedIn(result, response);
    }

    @PostMapping("/auth/refresh")
    @Operation(summary = "Rotate the admin refresh token")
    public AdminUserResponse refresh(@CookieValue(name = "fs_adm_rt", required = false) String refreshToken,
                                     HttpServletRequest request, HttpServletResponse response) {
        try {
            return signedIn(authService.refresh(refreshToken, RefreshToken.Audience.ADMIN,
                    ClientInfo.from(request)), response);
        } catch (RuntimeException e) {
            cookies.clear(response, AUD);
            throw e;
        }
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "End the admin session")
    public void logout(@CookieValue(name = "fs_adm_rt", required = false) String refreshToken,
                       HttpServletResponse response) {
        authService.logout(refreshToken);
        cookies.clear(response, AUD);
    }

    @GetMapping("/me")
    @Operation(summary = "The signed-in staff member and their permissions")
    public AdminUserResponse me() {
        return AdminUserResponse.of(userQueryService.get(CurrentUser.id()));
    }

    private AdminUserResponse signedIn(AuthResult result, HttpServletResponse response) {
        cookies.write(response, AUD, result.accessToken(), result.refreshToken(), result.refreshTtl());
        return AdminUserResponse.of(result.user());
    }
}
