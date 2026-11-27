package com.foodstore.payment.api;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.util.Hashing;
import com.foodstore.payment.application.PaymentGateway;
import com.foodstore.payment.application.PaymentGateway.ProviderPayment;
import com.foodstore.payment.application.PaymentSimulator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local stand-in for the Razorpay Checkout popup (mock provider only, never in prod): "pays" a provider order
 * and returns what Checkout hands the browser, so the storefront can call {@code /payments/razorpay/verify}
 * exactly as it will with Razorpay. The signature uses the mock's public test secret.
 */
@RestController
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.payments", name = "provider", havingValue = "mock", matchIfMissing = true)
@Tag(name = "Dev tools", description = "Only with the mock payment provider, outside production")
public class MockCheckoutController {

    private final PaymentSimulator simulator;
    private final PaymentGateway gateway;

    public MockCheckoutController(PaymentSimulator simulator, PaymentGateway gateway) {
        this.simulator = simulator;
        this.gateway = gateway;
    }

    public record MockPayRequest(@Pattern(regexp = "captured|authorized|failed") String outcome) {
    }

    public record MockCheckoutResult(String razorpayOrderId, String razorpayPaymentId, String razorpaySignature,
                                     String status) {
    }

    @PostMapping("/api/v1/dev/mock-checkout/{razorpayOrderId}")
    @Operation(summary = "Simulate Razorpay Checkout for a mock provider order (dev/test only)",
            description = "outcome: captured (default), authorized or failed. Then call /payments/razorpay/verify "
                    + "with the returned values.")
    public MockCheckoutResult pay(@PathVariable String razorpayOrderId,
                                  @Valid @RequestBody(required = false) MockPayRequest body) {
        String outcome = body == null || body.outcome() == null ? "captured" : body.outcome();
        ProviderPayment p;
        try {
            p = simulator.simulatePayment(razorpayOrderId, outcome, null);
        } catch (IllegalArgumentException unknown) {
            throw ApiException.notFound();
        }
        return new MockCheckoutResult(razorpayOrderId, p.id(),
                Hashing.hmacSha256Hex(gateway.keySecret(), razorpayOrderId + "|" + p.id()), p.status());
    }
}
