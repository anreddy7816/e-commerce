package com.foodstore.payment.api;

import com.foodstore.payment.application.WebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated by signature, not by cookie (CSRF-exempt, see SecurityConfig). */
@RestController
@Tag(name = "Webhooks")
public class RazorpayWebhookController {

    private final WebhookService webhooks;

    public RazorpayWebhookController(WebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping(value = "/api/v1/webhooks/razorpay", consumes = MediaType.ALL_VALUE)
    @Operation(summary = "Razorpay webhook (X-Razorpay-Signature over the raw body; deduped on x-razorpay-event-id)")
    public Map<String, String> receive(@RequestBody byte[] body,
                                       @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
                                       @RequestHeader(value = "x-razorpay-event-id", required = false) String eventId) {
        return Map.of("status", webhooks.receive(body, signature, eventId).name());
    }
}
