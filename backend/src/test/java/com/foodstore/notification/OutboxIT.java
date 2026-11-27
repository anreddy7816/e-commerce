package com.foodstore.notification;

import com.foodstore.notification.application.OutboxDispatcher;
import com.foodstore.support.OrderFixtures;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxIT extends OrderFixtures {

    @Test
    void failedSendsAreRetriedWithBackOffAndEventuallyGiveUp() throws Exception {
        placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        emails.setFailing(true);

        assertThat(dispatcher.dispatchDue()).isZero();
        Map<String, Object> row = jdbc.queryForMap("select status, attempts, last_error from notification_outbox");
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat((String) row.get("last_error")).contains("down");
        // not due again until the back-off has passed
        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(jdbc.queryForObject("select attempts from notification_outbox", Integer.class)).isEqualTo(1);

        for (int i = 2; i <= OutboxDispatcher.MAX_ATTEMPTS; i++) {
            clock.advance(Duration.ofHours(1));
            dispatcher.dispatchDue();
        }
        Map<String, Object> dead = jdbc.queryForMap("select status, attempts, payload::text as payload from notification_outbox");
        assertThat(dead.get("status")).isEqualTo("DEAD");
        assertThat(dead.get("attempts")).isEqualTo(OutboxDispatcher.MAX_ATTEMPTS);
        assertThat((String) dead.get("payload")).doesNotContain("secret.guestToken");
    }

    @Test
    void aRecoveredProviderSendsTheQueuedMessage() throws Exception {
        placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        emails.setFailing(true);
        dispatcher.dispatchDue();
        emails.setFailing(false);
        clock.advance(Duration.ofMinutes(2));
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(emails.sent()).hasSize(1);
        assertThat(jdbc.queryForObject("select status from notification_outbox", String.class)).isEqualTo("SENT");
    }

    @Test
    void customersWithoutAnEmailGetAText() throws Exception {
        // signing in by OTP creates an account with a phone number only
        mvc.perform(postJson("/api/v1/auth/otp/request", Map.of("phone", "9988776655")));
        String code = sms.lastCodeFor("+919988776655");
        MvcResult login = mvc.perform(postJson("/api/v1/auth/otp/verify", Map.of("phone", "9988776655", "code", code)))
                .andReturn();
        assertThat(login.getResponse().getStatus()).as(login.getResponse().getContentAsString()).isEqualTo(200);
        var session = cookie(login, "fs_at");

        Map<String, Object> body = new java.util.HashMap<>();
        body.put("items", List.of(item(ghee, 1)));
        body.put("shippingAddress", address("500001", "TS"));
        body.put("paymentMethod", "COD");
        placed(body, session);
        dispatcher.dispatchDue();
        assertThat(emails.sent()).isEmpty();
        assertThat(texts.sent()).hasSize(1);
        assertThat(texts.sent().get(0).phone()).isEqualTo("+919988776655");
        assertThat(texts.sent().get(0).text()).contains("confirmed");
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.foodstore.auth.infra.LogSmsSender sms;
}
