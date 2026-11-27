package com.foodstore.payment.api;

import com.foodstore.common.security.CurrentUser;
import com.foodstore.common.security.RateLimiter;
import com.foodstore.order.application.OrderService.OrderAccess;
import com.foodstore.order.application.OrderViews.OrderDetail;
import com.foodstore.payment.application.PaymentService;
import com.foodstore.payment.application.PaymentService.CheckoutSession;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Payments", description = "Razorpay Checkout: start a payment and verify the callback")
public class PaymentController {

    private static final String GUEST_TOKEN_HEADER = "X-Guest-Token";

    private final PaymentService payments;
    private final RateLimiter rateLimiter;

    public PaymentController(PaymentService payments, RateLimiter rateLimiter) {
        this.payments = payments;
        this.rateLimiter = rateLimiter;
    }

    public record StartPaymentRequest(@NotNull UUID orderId) {
    }

    public record VerifyPaymentRequest(@NotNull UUID orderId,
                                       @NotBlank @Size(max = 64) String razorpayOrderId,
                                       @NotBlank @Size(max = 64) String razorpayPaymentId,
                                       @NotBlank @Size(max = 128) String razorpaySignature) {
    }

    @PostMapping("/api/v1/payments/razorpay/order")
    @Operation(summary = "Start (or resume) paying for an unpaid online order",
            description = "Idempotent: returns the same Razorpay order while the order is unpaid, so retries "
                    + "never create a second one. Guests send X-Guest-Token.")
    public CheckoutSession start(@Valid @RequestBody StartPaymentRequest body,
                                 @RequestHeader(value = GUEST_TOKEN_HEADER, required = false) String guestToken,
                                 HttpServletRequest request) {
        rateLimiter.consume(RateLimiter.Limit.PAYMENT_PER_IP, request.getRemoteAddr());
        return payments.startCheckout(body.orderId(), new OrderAccess(CurrentUser.idOrNull(), guestToken));
    }

    @PostMapping("/api/v1/payments/razorpay/verify")
    @Operation(summary = "Verify the Checkout success callback and return the updated order",
            description = "The signature is checked and the payment is fetched from Razorpay before the order "
                    + "changes; the browser's word alone is never trusted.")
    public OrderDetail verify(@Valid @RequestBody VerifyPaymentRequest body,
                              @RequestHeader(value = GUEST_TOKEN_HEADER, required = false) String guestToken,
                              HttpServletRequest request) {
        rateLimiter.consume(RateLimiter.Limit.PAYMENT_PER_IP, request.getRemoteAddr());
        return payments.verify(body.orderId(), new OrderAccess(CurrentUser.idOrNull(), guestToken),
                body.razorpayOrderId(), body.razorpayPaymentId(), body.razorpaySignature());
    }
}
