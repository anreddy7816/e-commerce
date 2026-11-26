package com.foodstore.auth;

import com.foodstore.auth.infra.LogSmsSender;
import com.foodstore.support.IntegrationTest;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OtpLoginIT extends IntegrationTest {

    private static final String PHONE = "+919812345678";

    @Autowired
    private LogSmsSender sms;

    private void requestOtp(String phone) throws Exception {
        mvc.perform(postJson("/api/v1/auth/otp/request", Map.of("phone", phone)))
                .andExpect(status().isAccepted());
    }

    private MvcResult verify(String phone, String code) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/otp/verify",
                Map.of("phone", phone, "code", code, "fullName", "Ravi"))).andReturn();
    }

    @Test
    void firstOtpSignInCreatesVerifiedCustomer() throws Exception {
        requestOtp("98123 45678");
        String code = sms.lastCodeFor(PHONE);
        assertThat(code).matches("\\d{6}");

        MvcResult result = verify("9812345678", code);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(result).get("phoneVerified").asBoolean()).isTrue();
        assertThat(body(result).get("fullName").asText()).isEqualTo("Ravi");

        mvc.perform(get("/api/v1/me").cookie(cookie(result, "fs_at")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value(PHONE));

        String stored = jdbc.queryForObject("select code_hash from otp_challenges", String.class);
        assertThat(stored).isNotEqualTo(code).hasSize(64);
    }

    @Test
    void codeCanOnlyBeUsedOnce() throws Exception {
        requestOtp(PHONE);
        String code = sms.lastCodeFor(PHONE);
        assertThat(verify(PHONE, code).getResponse().getStatus()).isEqualTo(200);
        assertThat(verify(PHONE, code).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void tooManyWrongAttemptsBurnTheCode() throws Exception {
        requestOtp(PHONE);
        String code = sms.lastCodeFor(PHONE);
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            MvcResult r = verify(PHONE, wrong);
            assertThat(r.getResponse().getStatus()).isEqualTo(401);
            assertThat(body(r).get("code").asText()).isEqualTo("INVALID_OTP");
        }
        assertThat(verify(PHONE, code).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void codeExpiresAfterFiveMinutes() throws Exception {
        requestOtp(PHONE);
        String code = sms.lastCodeFor(PHONE);
        clock.advance(Duration.ofMinutes(6));
        assertThat(verify(PHONE, code).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void newCodeInvalidatesThePreviousOne() throws Exception {
        requestOtp(PHONE);
        String first = sms.lastCodeFor(PHONE);
        requestOtp(PHONE);
        String second = sms.lastCodeFor(PHONE);
        if (!first.equals(second)) {
            assertThat(verify(PHONE, first).getResponse().getStatus()).isEqualTo(401);
        }
        assertThat(verify(PHONE, second).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void otpRequestsAreRateLimitedPerPhone() throws Exception {
        for (int i = 0; i < 3; i++) {
            requestOtp(PHONE);
        }
        mvc.perform(postJson("/api/v1/auth/otp/request", Map.of("phone", PHONE)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void invalidPhoneIsRejected() throws Exception {
        mvc.perform(postJson("/api/v1/auth/otp/request", Map.of("phone", "12345")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void otpSignInReusesExistingAccountWithSamePhone() throws Exception {
        mvc.perform(postJson("/api/v1/auth/register", registration("phoneuser@example.com", PHONE)))
                .andExpect(status().isCreated());
        requestOtp(PHONE);
        MvcResult result = verify(PHONE, sms.lastCodeFor(PHONE));
        assertThat(body(result).get("email").asText()).isEqualTo("phoneuser@example.com");
        assertThat(jdbc.queryForObject("select count(*) from users", Integer.class)).isEqualTo(1);
    }
}
