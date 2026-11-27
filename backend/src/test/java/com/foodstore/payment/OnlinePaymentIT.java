package com.foodstore.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.payment.application.PaymentGateway.ProviderPayment;
import com.foodstore.support.OrderFixtures;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;

class OnlinePaymentIT extends OrderFixtures {

    // ------------------------------------------------------------------ happy paths

    @Test
    void onlineOrderHoldsStockUntilPaidAndHoldsTheConfirmationEmail() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        assertThat(placed.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(placed.get("paymentStatus").asText()).isEqualTo("PENDING");
        assertThat(placed.get("paymentRequired").asBoolean()).isTrue();
        assertThat(placed.get("grandTotal").asText()).isEqualTo("490.00");
        assertThat(placed.get("paymentDueAt").isNull()).isFalse();

        assertThat(reserved(ghee)).isEqualTo(1);
        assertThat(onHand(ghee)).isEqualTo(10);
        assertThat(sellable(ghee)).isEqualTo(9);
        // the confirmation is queued but held until payment
        assertThat(dispatcher.dispatchDue()).isZero();
        assertThat(jdbc.queryForObject("select status from notification_outbox", String.class)).isEqualTo("HELD");
    }

    @Test
    void checkoutCallbackWithValidSignatureConfirmsTheOrder() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();

        MvcResult start = startPayment(orderId, token);
        assertThat(start.getResponse().getStatus()).isEqualTo(200);
        JsonNode session = body(start);
        assertThat(session.get("keyId").asText()).isEqualTo("rzp_test_mock");
        assertThat(session.get("amountPaise").asLong()).isEqualTo(49000);
        assertThat(session.get("currency").asText()).isEqualTo("INR");
        assertThat(session.get("prefill").get("contact").asText()).isEqualTo("+919876543210");
        String providerOrder = session.get("razorpayOrderId").asText();
        // starting again reuses the same provider order (no second Razorpay order for one order)
        assertThat(providerOrder(orderId, token)).isEqualTo(providerOrder);

        ProviderPayment paid = gateway.simulatePayment(providerOrder, "captured", null);
        MvcResult verified = verify(orderId, token, providerOrder, paid.id(), checkoutSignature(providerOrder, paid.id()));
        assertThat(verified.getResponse().getStatus()).as(verified.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode order = body(verified);
        assertThat(orderStatus(order)).isEqualTo("CONFIRMED");
        assertThat(paymentStatus(order)).isEqualTo("PAID");
        assertThat(order.get("paymentDueAt").isNull()).isTrue();
        assertThat(order.get("payments").get(0).get("status").asText()).isEqualTo("CAPTURED");
        assertThat(order.get("payments").get(0).get("method").asText()).isEqualTo("upi");

        assertThat(onHand(ghee)).isEqualTo(9);
        assertThat(reserved(ghee)).isZero();
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(emails.sent().get(0).body()).contains("paid online").contains("#token=" + token);

        // the webhook for the same payment arriving afterwards changes nothing
        assertThat(webhook("payment.captured", paid, "evt_after_verify")).isEqualTo("PROCESSED");
        assertThat(onHand(ghee)).isEqualTo(9);
        assertThat(jdbc.queryForObject("select count(*) from refunds", Integer.class)).isZero();
    }

    @Test
    void storefrontFlowWithTheMockCheckoutEndpoint() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);

        MvcResult popup = mvc.perform(postJson("/api/v1/dev/mock-checkout/" + providerOrder, java.util.Map.of()))
                .andReturn();
        assertThat(popup.getResponse().getStatus()).isEqualTo(200);
        JsonNode result = body(popup);
        MvcResult verified = verify(orderId, token, result.get("razorpayOrderId").asText(),
                result.get("razorpayPaymentId").asText(), result.get("razorpaySignature").asText());
        assertThat(orderStatus(body(verified))).isEqualTo("CONFIRMED");

        assertThat(mvc.perform(postJson("/api/v1/dev/mock-checkout/order_unknown", java.util.Map.of()))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void webhookAloneConfirmsTheOrderAndDuplicatesAreIgnored() throws Exception {
        JsonNode placed = onlineGuestOrder(2);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        ProviderPayment paid = gateway.simulatePayment(providerOrder(orderId, token), "captured", null);

        assertThat(webhook("payment.captured", paid, "evt_1")).isEqualTo("PROCESSED");
        assertThat(webhook("payment.captured", paid, "evt_1")).isEqualTo("DUPLICATE");
        assertThat(webhook("order.paid", paid, "evt_2")).isEqualTo("PROCESSED");

        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CONFIRMED");
        assertThat(order.get("payments")).hasSize(1);
        assertThat(onHand(ghee)).isEqualTo(8);
        assertThat(jdbc.queryForObject("select count(*) from payment_events", Integer.class)).isEqualTo(2);
        // personal data is stripped from the stored event payloads
        assertThat(jdbc.queryForList("select payload::text from payment_events", String.class))
                .noneMatch(p -> p.contains("someone@example.com") || p.contains("+919876543210"));
    }

    @Test
    void outOfOrderEventsNeverMoveAPaymentBackwards() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);
        ProviderPayment captured = gateway.simulatePayment(providerOrder, "captured", null);
        ProviderPayment authorized = new ProviderPayment(captured.id(), providerOrder, captured.amountPaise(), "INR",
                "authorized", "upi", null, null);
        ProviderPayment failed = new ProviderPayment(captured.id(), providerOrder, captured.amountPaise(), "INR",
                "failed", "upi", "BAD_REQUEST_ERROR", "late failure");

        webhook("payment.captured", captured, "evt_c");
        webhook("payment.authorized", authorized, "evt_a");
        webhook("payment.failed", failed, "evt_f");

        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CONFIRMED");
        assertThat(paymentStatus(order)).isEqualTo("PAID");
        assertThat(order.get("payments").get(0).get("status").asText()).isEqualTo("CAPTURED");
    }

    @Test
    void aFailedAttemptCanBeFollowedByASuccessfulOne() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);

        ProviderPayment declined = gateway.simulatePayment(providerOrder, "failed", null);
        webhook("payment.failed", declined, "evt_fail");
        JsonNode afterFailure = order(orderId, token);
        assertThat(orderStatus(afterFailure)).isEqualTo("PENDING_PAYMENT");
        assertThat(paymentStatus(afterFailure)).isEqualTo("FAILED");
        assertThat(afterFailure.get("payments").get(0).get("failureReason").asText()).contains("declined");
        assertThat(reserved(ghee)).isEqualTo(1);   // stock stays held while the customer may retry

        // retry: same provider order, new payment id → a second attempt row
        assertThat(providerOrder(orderId, token)).isEqualTo(providerOrder);
        assertThat(paymentStatus(order(orderId, token))).isEqualTo("PENDING");
        ProviderPayment ok = gateway.simulatePayment(providerOrder, "captured", null);
        webhook("payment.captured", ok, "evt_ok");

        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CONFIRMED");
        assertThat(order.get("payments")).hasSize(2);
    }

    @Test
    void upiPaymentReportedFailedThenCapturedStillConfirms() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        ProviderPayment p = gateway.simulatePayment(providerOrder(orderId, token), "failed", null);
        webhook("payment.failed", p, "evt_1");
        webhook("payment.captured", gateway.setStatus(p.id(), "captured"), "evt_2");
        assertThat(orderStatus(order(orderId, token))).isEqualTo("CONFIRMED");
    }

    // ------------------------------------------------------------------ rejections

    @Test
    void badCheckoutSignatureIsRejectedAndChangesNothing() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);
        ProviderPayment paid = gateway.simulatePayment(providerOrder, "captured", null);

        MvcResult r = verify(orderId, token, providerOrder, paid.id(), checkoutSignature(providerOrder, "pay_other"));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("code").asText()).isEqualTo("PAYMENT_VERIFICATION_FAILED");
        // a provider order belonging to a different order is rejected too
        assertThat(verify(orderId, token, "order_unknown", paid.id(), checkoutSignature("order_unknown", paid.id()))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(orderStatus(order(orderId, token))).isEqualTo("PENDING_PAYMENT");
        assertThat(reserved(ghee)).isEqualTo(1);
    }

    @Test
    void callbackForAPaymentThatIsNotCapturedDoesNotConfirm() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);
        // the browser says "success" but the provider only has an authorization so far
        ProviderPayment authorized = gateway.simulatePayment(providerOrder, "authorized", null);
        MvcResult r = verify(orderId, token, providerOrder, authorized.id(),
                checkoutSignature(providerOrder, authorized.id()));
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(orderStatus(body(r))).isEqualTo("PENDING_PAYMENT");
        assertThat(body(r).get("payments").get(0).get("status").asText()).isEqualTo("AUTHORIZED");
    }

    @Test
    void webhookWithBadOrMissingSignatureIsRejectedAndNotStored() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        ProviderPayment paid = gateway.simulatePayment(
                providerOrder(placed.get("orderId").asText(), placed.get("guestAccessToken").asText()), "captured", null);
        String body = webhookBody("payment.captured", paid);

        MvcResult bad = sendWebhook(body, "evt_x", "0".repeat(64));
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(bad).get("code").asText()).isEqualTo("INVALID_WEBHOOK_SIGNATURE");
        assertThat(sendWebhook(body, "evt_y", null).getResponse().getStatus()).isEqualTo(400);
        // signed with the right secret but the body was altered on the way
        String signed = com.foodstore.common.util.Hashing.hmacSha256Hex(
                com.foodstore.payment.infra.MockPaymentGateway.WEBHOOK_SECRET, body);
        assertThat(sendWebhook(body.replace("49000", "100"), "evt_z", signed).getResponse().getStatus())
                .isEqualTo(400);

        assertThat(jdbc.queryForObject("select count(*) from payment_events", Integer.class)).isZero();
        assertThat(orderStatus(order(placed.get("orderId").asText(), placed.get("guestAccessToken").asText())))
                .isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void capturedAmountThatDoesNotMatchTheOrderIsNotApplied() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        ProviderPayment wrong = gateway.simulatePayment(providerOrder(orderId, token), "captured", 100L);
        webhook("payment.captured", wrong, "evt_wrong");

        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("PENDING_PAYMENT");
        assertThat(order.get("payments").get(0).get("failureReason").asText()).startsWith("AMOUNT_MISMATCH");
        assertThat(onHand(ghee)).isEqualTo(10);
    }

    @Test
    void codOrdersAndPaidOrdersCantStartAPayment() throws Exception {
        JsonNode cod = placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        MvcResult r = startPayment(cod.get("orderId").asText(), cod.get("guestAccessToken").asText());
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(r).get("code").asText()).isEqualTo("ORDER_NOT_PAYABLE");

        JsonNode online = onlineGuestOrder(1);
        // without the guest token the order doesn't exist for the caller
        assertThat(startPayment(online.get("orderId").asText(), null).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void providerOutageWhenStartingAPaymentIsA502() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        gateway.setUnavailable(true);
        MvcResult r = startPayment(placed.get("orderId").asText(), placed.get("guestAccessToken").asText());
        assertThat(r.getResponse().getStatus()).isEqualTo(502);
        assertThat(body(r).get("code").asText()).isEqualTo("PAYMENT_PROVIDER_ERROR");
        assertThat(jdbc.queryForObject("select count(*) from payments", Integer.class)).isZero();
    }

    // ------------------------------------------------------------------ payment window

    @Test
    void unpaidOrderIsCancelledAfterThePaymentWindowAndItsStockAndCouponReleased() throws Exception {
        java.util.Map<String, Object> c = coupon("SAVE50", "FLAT", "50");
        c.put("usageLimitTotal", 1);
        createCoupon(c);
        java.util.Map<String, Object> body = guestOrder(List.of(item(ghee, 2)), "ONLINE", GUEST_PHONE);
        body.put("couponCode", "SAVE50");
        JsonNode placed = placed(body);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        providerOrder(orderId, token);   // customer opened Checkout but never paid
        assertThat(jdbc.queryForObject("select used_count from coupons", Integer.class)).isEqualTo(1);

        clock.advance(Duration.ofMinutes(14));
        assertThat(timeouts.expireOverdueOrders()).isZero();
        clock.advance(Duration.ofMinutes(2));
        assertThat(timeouts.expireOverdueOrders()).isEqualTo(1);

        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CANCELLED");
        assertThat(order.get("cancellation").get("reason").asText()).isEqualTo("PAYMENT_TIMEOUT");
        assertThat(order.get("cancellation").get("cancelledBy").asText()).isEqualTo("SYSTEM");
        assertThat(reserved(ghee)).isZero();
        assertThat(sellable(ghee)).isEqualTo(10);
        assertThat(jdbc.queryForObject("select used_count from coupons", Integer.class)).isZero();
        assertThat(jdbc.queryForList("select status from stock_reservations", String.class)).containsOnly("EXPIRED");
        // the held confirmation is dropped and a cancellation message is queued instead
        assertThat(jdbc.queryForList("select template from notification_outbox", String.class))
                .containsExactly("ORDER_CANCELLED");
        assertThat(startPayment(orderId, token).getResponse().getStatus()).isEqualTo(409);
        assertThat(timeouts.expireOverdueOrders()).isZero();
    }

    @Test
    void expiryChecksTheProviderFirstAndConfirmsAPaymentWhoseWebhookWasMissed() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        gateway.simulatePayment(providerOrder(orderId, token), "captured", null);   // webhook never arrives

        clock.advance(Duration.ofMinutes(16));
        assertThat(timeouts.expireOverdueOrders()).isZero();
        assertThat(orderStatus(order(orderId, token))).isEqualTo("CONFIRMED");
        assertThat(onHand(ghee)).isEqualTo(9);
    }

    @Test
    void ordersAreNotCancelledWhileTheProviderCantBeAsked() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        providerOrder(orderId, token);
        gateway.setUnavailable(true);
        clock.advance(Duration.ofMinutes(16));
        assertThat(timeouts.expireOverdueOrders()).isZero();
        assertThat(orderStatus(order(orderId, token))).isEqualTo("PENDING_PAYMENT");

        gateway.setUnavailable(false);
        assertThat(timeouts.expireOverdueOrders()).isEqualTo(1);
    }

    @Test
    void reconciliationPicksUpMissedWebhooks() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        gateway.simulatePayment(providerOrder(orderId, token), "captured", null);
        assertThat(timeouts.reconcilePendingOrders()).isZero();   // too recent
        clock.advance(Duration.ofMinutes(6));
        assertThat(timeouts.reconcilePendingOrders()).isEqualTo(1);
        assertThat(orderStatus(order(orderId, token))).isEqualTo("CONFIRMED");
    }

    @Test
    void latePaymentReinstatesATimedOutOrderWhenStockIsStillThere() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);
        clock.advance(Duration.ofMinutes(16));
        timeouts.expireOverdueOrders();
        assertThat(orderStatus(order(orderId, token))).isEqualTo("CANCELLED");

        ProviderPayment late = gateway.simulatePayment(providerOrder, "captured", null);
        webhook("payment.captured", late, "evt_late");
        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CONFIRMED");
        assertThat(paymentStatus(order)).isEqualTo("PAID");
        assertThat(order.get("cancellation").isNull()).isTrue();
        assertThat(onHand(ghee)).isEqualTo(9);
        assertThat(jdbc.queryForObject("select count(*) from refunds", Integer.class)).isZero();
    }

    @Test
    void latePaymentForATimedOutOrderWhoseStockIsGoneIsRefunded() throws Exception {
        JsonNode placed = placed(guestOrder(List.of(item(honey, 3)), "ONLINE", GUEST_PHONE));
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);
        clock.advance(Duration.ofMinutes(16));
        timeouts.expireOverdueOrders();
        // someone else buys the released honey
        placed(guestOrder(List.of(item(honey, 3)), "COD", "9123456789"));

        webhook("payment.captured", gateway.simulatePayment(providerOrder, "captured", null), "evt_late");
        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CANCELLED");
        assertThat(paymentStatus(order)).isEqualTo("PAID");
        assertThat(order.get("refunds")).hasSize(1);
        assertThat(order.get("refunds").get(0).get("type").asText()).isEqualTo("LATE_PAYMENT");
        assertThat(order.get("refunds").get(0).get("status").asText()).isEqualTo("APPROVED");
        assertThat(order.get("refunds").get(0).get("amount").asText()).isEqualTo(placed.get("grandTotal").asText());
        assertThat(onHand(honey)).isZero();
    }

    @Test
    void aSecondPaymentForAnAlreadyPaidOrderIsRefunded() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);
        webhook("payment.captured", gateway.simulatePayment(providerOrder, "captured", null), "evt_1");
        webhook("payment.captured", gateway.simulatePayment(providerOrder, "captured", null), "evt_2");

        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CONFIRMED");
        assertThat(order.get("refunds")).hasSize(1);
        assertThat(order.get("refunds").get(0).get("type").asText()).isEqualTo("DUPLICATE_PAYMENT");
        assertThat(onHand(ghee)).isEqualTo(9);
    }
}
