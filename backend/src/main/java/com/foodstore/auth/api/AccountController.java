package com.foodstore.auth.api;

import com.foodstore.auth.api.AuthDtos.ChangePasswordRequest;
import com.foodstore.auth.application.AuthService;
import com.foodstore.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Account")
public class AccountController {

    private final AuthService authService;

    public AccountController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/api/v1/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Change (or set) the password; other sessions are signed out")
    public void changePassword(@Valid @RequestBody ChangePasswordRequest body, @AuthenticationPrincipal Jwt jwt) {
        String sid = jwt.getClaimAsString("sid");
        authService.changePassword(CurrentUser.id(), sid == null ? null : UUID.fromString(sid),
                body.currentPassword(), body.newPassword());
    }
}
