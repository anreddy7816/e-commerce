package com.foodstore.auth.api;

import com.foodstore.auth.api.AuthDtos.AuthUserResponse;
import com.foodstore.auth.api.AuthDtos.CsrfResponse;
import com.foodstore.auth.api.AuthDtos.LoginRequest;
import com.foodstore.auth.api.AuthDtos.OtpRequest;
import com.foodstore.auth.api.AuthDtos.OtpVerifyRequest;
import com.foodstore.auth.api.AuthDtos.RegisterRequest;
import com.foodstore.auth.application.AuthResult;
import com.foodstore.auth.application.AuthService;
import com.foodstore.auth.application.OtpService;
import com.foodstore.auth.domain.RefreshToken;
import com.foodstore.common.security.AuthCookies;
import com.foodstore.common.web.ClientInfo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth", description = "Customer sign-up, sign-in and session management")
public class AuthController {

    private static final AuthCookies.Audience AUD = AuthCookies.Audience.CUSTOMER;

    private final AuthService authService;
    private final OtpService otpService;
    private final AuthCookies cookies;

    public AuthController(AuthService authService, OtpService otpService, AuthCookies cookies) {
        this.authService = authService;
        this.otpService = otpService;
        this.cookies = cookies;
    }

    @GetMapping("/csrf")
    @Operation(summary = "Issue the XSRF-TOKEN cookie; send its value back in the X-XSRF-TOKEN header")
    public CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getToken());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a customer account and sign in")
    public AuthUserResponse register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request,
                                     HttpServletResponse response) {
        AuthResult result = authService.register(
                new AuthService.RegisterCommand(body.fullName(), body.email(), body.phone(), body.password()),
                ClientInfo.from(request));
        return signedIn(result, response);
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in with email or mobile number and password")
    public AuthUserResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
                                  HttpServletResponse response) {
        AuthResult result = authService.login(body.identifier(), body.password(), RefreshToken.Audience.CUSTOMER,
                ClientInfo.from(request));
        return signedIn(result, response);
    }

    @PostMapping("/otp/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Send a 6-digit sign-in code by SMS")
    public void requestOtp(@Valid @RequestBody OtpRequest body, HttpServletRequest request) {
        otpService.requestLoginOtp(body.phone(), ClientInfo.from(request));
    }

    @PostMapping("/otp/verify")
    @Operation(summary = "Sign in with the SMS code (creates the account on first sign-in)")
    public AuthUserResponse verifyOtp(@Valid @RequestBody OtpVerifyRequest body, HttpServletRequest request,
                                      HttpServletResponse response) {
        AuthResult result = otpService.verifyLoginOtp(body.phone(), body.code(), body.fullName(),
                ClientInfo.from(request));
        return signedIn(result, response);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate the refresh token cookie and issue a new access token cookie")
    public AuthUserResponse refresh(@CookieValue(name = "fs_rt", required = false) String refreshToken,
                                    HttpServletRequest request, HttpServletResponse response) {
        try {
            return signedIn(authService.refresh(refreshToken, RefreshToken.Audience.CUSTOMER,
                    ClientInfo.from(request)), response);
        } catch (RuntimeException e) {
            cookies.clear(response, AUD);
            throw e;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "End this session")
    public void logout(@CookieValue(name = "fs_rt", required = false) String refreshToken,
                       HttpServletResponse response) {
        authService.logout(refreshToken);
        cookies.clear(response, AUD);
    }

    private AuthUserResponse signedIn(AuthResult result, HttpServletResponse response) {
        cookies.write(response, AUD, result.accessToken(), result.refreshToken(), result.refreshTtl());
        return AuthUserResponse.of(result.user());
    }
}
