package com.foodstore.auth;

import com.foodstore.support.IntegrationTest;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CustomerAuthIT extends IntegrationTest {

    private MvcResult register(String email, String phone) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/register", registration(email, phone)))
                .andExpect(status().isCreated())
                .andReturn();
    }

    private MvcResult login(String identifier, String password) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/login", Map.of("identifier", identifier, "password", password)))
                .andReturn();
    }

    @Test
    void registerSignsInWithHttpOnlyCookiesAndReturnsProfile() throws Exception {
        MvcResult result = register("Priya@Example.com", "98765 43210");

        assertThat(body(result).get("email").asText()).isEqualTo("priya@example.com");
        assertThat(body(result).get("phone").asText()).isEqualTo("+919876543210");
        assertThat(body(result).has("passwordHash")).isFalse();

        Cookie access = cookie(result, "fs_at");
        Cookie refresh = cookie(result, "fs_rt");
        assertThat(access.isHttpOnly()).isTrue();
        assertThat(access.getPath()).isEqualTo("/api");
        assertThat(refresh.isHttpOnly()).isTrue();
        assertThat(refresh.getPath()).isEqualTo("/api/v1/auth");
        assertThat(result.getResponse().getHeaders("Set-Cookie")).allMatch(h -> h.contains("SameSite=Lax"));

        mvc.perform(get("/api/v1/me").cookie(access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Test Customer"));

        String hash = jdbc.queryForObject("select password_hash from users", String.class);
        assertThat(hash).startsWith("{bcrypt}").doesNotContain("correct horse battery");
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() throws Exception {
        register("dup@example.com", null);
        mvc.perform(postJson("/api/v1/auth/register", registration("DUP@example.com", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void weakPasswordAndInvalidFieldsAreRejected() throws Exception {
        Map<String, Object> weak = registration("weak@example.com", null);
        weak.put("password", "password123");
        mvc.perform(postJson("/api/v1/auth/register", weak))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));

        Map<String, Object> invalid = registration("not-an-email", "12345");
        mvc.perform(postJson("/api/v1/auth/register", invalid))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PROBLEM_JSON_VALUE))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    @Test
    void loginByEmailOrPhone() throws Exception {
        register("login@example.com", "9876500001");
        assertThat(login("LOGIN@example.com", "correct horse battery").getResponse().getStatus()).isEqualTo(200);
        assertThat(login("+91 98765 00001", "correct horse battery").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void wrongPasswordAndUnknownUserGiveTheSameError() throws Exception {
        register("someone@example.com", null);
        MvcResult wrong = login("someone@example.com", "not the password");
        MvcResult unknown = login("nobody@example.com", "not the password");
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(401);
        assertThat(body(wrong).get("detail")).isEqualTo(body(unknown).get("detail"));
        assertThat(body(wrong).get("code").asText()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void accountLocksAfterFiveFailuresAndUnlocksAfterLockoutPeriod() throws Exception {
        register("lock@example.com", null);
        for (int i = 0; i < 5; i++) {
            assertThat(login("lock@example.com", "wrong password!").getResponse().getStatus()).isEqualTo(401);
        }
        MvcResult locked = login("lock@example.com", "correct horse battery");
        assertThat(locked.getResponse().getStatus()).isEqualTo(423);
        assertThat(body(locked).get("code").asText()).isEqualTo("ACCOUNT_LOCKED");

        clock.advance(Duration.ofMinutes(16));
        assertThat(login("lock@example.com", "correct horse battery").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void loginIsRateLimitedPerIdentifier() throws Exception {
        int last = 0;
        for (int i = 0; i < 11; i++) {
            last = login("ratelimit@example.com", "whatever pass").getResponse().getStatus();
        }
        assertThat(last).isEqualTo(429);
    }

    @Test
    void refreshRotatesTokensAndReuseOfOldTokenRevokesTheSession() throws Exception {
        MvcResult reg = register("rotate@example.com", null);
        Cookie firstRefresh = cookie(reg, "fs_rt");

        MvcResult refreshed = mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(firstRefresh))
                .andExpect(status().isOk()).andReturn();
        Cookie secondRefresh = cookie(refreshed, "fs_rt");
        assertThat(secondRefresh.getValue()).isNotEqualTo(firstRefresh.getValue());

        // Attacker replays the old token later: rejected, and the whole family is revoked.
        clock.advance(Duration.ofMinutes(1));
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(firstRefresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(secondRefresh))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentRefreshWithinGraceWindowDoesNotRevokeTheSession() throws Exception {
        MvcResult reg = register("tabs@example.com", null);
        Cookie original = cookie(reg, "fs_rt");
        MvcResult tab1 = mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(original))
                .andExpect(status().isOk()).andReturn();
        // second tab uses the same (just rotated) token a moment later
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(original))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(cookie(tab1, "fs_rt")))
                .andExpect(status().isOk());
    }

    @Test
    void refreshTokenExpires() throws Exception {
        MvcResult reg = register("expire@example.com", null);
        clock.advance(Duration.ofDays(31));
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(cookie(reg, "fs_rt")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesRefreshTokenAndClearsCookies() throws Exception {
        MvcResult reg = register("logout@example.com", null);
        MvcResult out = mvc.perform(post("/api/v1/auth/logout").with(xsrf()).cookie(cookie(reg, "fs_rt")))
                .andExpect(status().isNoContent()).andReturn();
        assertThat(cookie(out, "fs_at").getMaxAge()).isZero();
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(cookie(reg, "fs_rt")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void stateChangingRequestsRequireCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("identifier", "a@b.com", "password", "whatever"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    void doubleSubmitCsrfFlowWorksWithRealCookie() throws Exception {
        MvcResult csrfResult = mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
        Cookie xsrf = cookie(csrfResult, "XSRF-TOKEN");
        assertThat(xsrf).isNotNull();
        assertThat(xsrf.isHttpOnly()).isFalse();

        mvc.perform(post("/api/v1/auth/register").cookie(xsrf).header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(registration("csrf@example.com", null))))
                .andExpect(status().isCreated());
    }

    @Test
    void protectedEndpointWithoutSessionReturnsProblemJson401() throws Exception {
        mvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PROBLEM_JSON_VALUE))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    void tamperedOrForeignTokenIsRejected() throws Exception {
        mvc.perform(get("/api/v1/me").cookie(new Cookie("fs_at", "eyJhbGciOiJSUzI1NiJ9.e30.invalid")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredAccessCookieDoesNotBreakPublicEndpoints() throws Exception {
        mvc.perform(postJson("/api/v1/auth/login", Map.of("identifier", "x@y.com", "password", "whatever pass"))
                        .cookie(new Cookie("fs_at", "garbage")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void changePasswordRevokesOtherSessionsButKeepsCurrent() throws Exception {
        MvcResult device1 = register("change@example.com", null);
        MvcResult device2 = login("change@example.com", "correct horse battery");

        mvc.perform(postJson("/api/v1/me/password",
                        Map.of("currentPassword", "correct horse battery", "newPassword", "a brand new secret"))
                        .cookie(cookie(device1, "fs_at")))
                .andExpect(status().isNoContent());

        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(cookie(device2, "fs_rt")))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").with(xsrf()).cookie(cookie(device1, "fs_rt")))
                .andExpect(status().isOk());
        assertThat(login("change@example.com", "a brand new secret").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void changePasswordRequiresCorrectCurrentPassword() throws Exception {
        MvcResult reg = register("wrongcurrent@example.com", null);
        mvc.perform(postJson("/api/v1/me/password",
                        Map.of("currentPassword", "nope nope nope", "newPassword", "a brand new secret"))
                        .cookie(cookie(reg, "fs_at")))
                .andExpect(status().isUnauthorized());
    }
}
