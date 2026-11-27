package com.foodstore.order.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.foodstore.checkout.application.QuoteService;
import com.foodstore.common.idempotency.IdempotencyService;
import com.foodstore.common.security.CurrentUser;
import com.foodstore.common.security.RateLimiter;
import com.foodstore.common.util.Hashing;
import com.foodstore.common.web.PageResponse;
import com.foodstore.order.application.OrderPlacementService;
import com.foodstore.order.application.OrderPlacementService.GuestContact;
import com.foodstore.order.application.OrderPlacementService.PlaceOrderCommand;
import com.foodstore.order.application.OrderPlacementService.ShippingAddress;
import com.foodstore.order.application.OrderService;
import com.foodstore.order.application.OrderService.OrderAccess;
import com.foodstore.order.application.OrderViews.OrderDetail;
import com.foodstore.order.application.OrderViews.OrderPlaced;
import com.foodstore.order.application.OrderViews.OrderSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Orders", description = "Placing, viewing and cancelling orders (customers and guests)")
public class OrderController {

    /** Header carrying a guest order's access token (shown once at placement and in the confirmation email). */
    public static final String GUEST_TOKEN_HEADER = "X-Guest-Token";

    private final OrderPlacementService placement;
    private final OrderService orders;
    private final RateLimiter rateLimiter;
    private final ObjectMapper json;

    public OrderController(OrderPlacementService placement, OrderService orders, RateLimiter rateLimiter,
                           ObjectMapper json) {
        this.placement = placement;
        this.orders = orders;
        this.rateLimiter = rateLimiter;
        this.json = json;
    }

    public record ItemRequest(@NotNull UUID variantId, @Min(1) @Max(20) int qty) {
    }

    public record ShippingAddressRequest(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Size(max = 20) String phone,
            @NotBlank @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @Size(max = 120) String landmark,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$") @Schema(example = "TS") String stateCode,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]{5}$", message = "must be a valid 6-digit PIN code") String pincode) {
    }

    public record GuestRequest(@NotBlank @Email @Size(max = 254) String email,
                               @NotBlank @Size(max = 20) String phone) {
    }

    public record PlaceOrderRequest(
            @NotEmpty @Size(max = 50) List<@Valid ItemRequest> items,
            @Schema(description = "A saved address (signed-in customers)") UUID shippingAddressId,
            @Valid @Schema(description = "Address typed at checkout (required for guests)")
            ShippingAddressRequest shippingAddress,
            @Valid @Schema(description = "Guest contact details (required when not signed in)") GuestRequest guest,
            @Size(max = 30) String couponCode,
            @NotNull QuoteService.PaymentMethod paymentMethod,
            @Size(max = 500) String customerNote) {
    }

    public record CancelRequest(@Size(max = 500) String reason) {
    }

    @PostMapping("/api/v1/orders")
    @Operation(summary = "Place an order",
            description = "Prices are recomputed on the server; stock is reserved FEFO. Requires an Idempotency-Key "
                    + "header: repeating a request with the same key returns the first response (201) without "
                    + "placing another order. Guests receive guestAccessToken once; a repeated guest request "
                    + "returns a new token and the previous one stops working.")
    public ResponseEntity<OrderPlaced> place(
            @Parameter(description = "Unique per checkout attempt, e.g. a UUID", required = true)
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PlaceOrderRequest body, HttpServletRequest request) throws Exception {
        String key = IdempotencyService.requireValidKey(idempotencyKey);
        rateLimiter.consume(RateLimiter.Limit.PLACE_ORDER_PER_IP, request.getRemoteAddr());
        String hash = Hashing.sha256Hex(json.writeValueAsBytes(body));
        ShippingAddressRequest a = body.shippingAddress();
        var result = placement.place(new PlaceOrderCommand(
                body.items().stream().map(i -> new QuoteService.Item(i.variantId(), i.qty())).toList(),
                CurrentUser.idOrNull(), body.shippingAddressId(),
                a == null ? null : new ShippingAddress(a.fullName(), a.phone(), a.line1(), a.line2(), a.landmark(),
                        a.city(), a.stateCode(), a.pincode()),
                body.guest() == null ? null : new GuestContact(body.guest().email(), body.guest().phone()),
                body.couponCode(), body.paymentMethod(), body.customerNote()), key, hash);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.order());
    }

    @GetMapping("/api/v1/orders")
    @Operation(summary = "Order history of the signed-in customer, newest first")
    public PageResponse<OrderSummary> list(@RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        return orders.listForCustomer(CurrentUser.id(), PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @GetMapping("/api/v1/orders/{id}")
    @Operation(summary = "Order details (owner, or guest with X-Guest-Token)")
    public OrderDetail get(@PathVariable UUID id,
                           @RequestHeader(value = GUEST_TOKEN_HEADER, required = false) String guestToken) {
        return orders.get(id, new OrderAccess(CurrentUser.idOrNull(), guestToken));
    }

    @PostMapping("/api/v1/orders/{id}/cancel")
    @Operation(summary = "Cancel an order that is unpaid or not yet being prepared",
            description = "Stock and coupon are released; a paid order gets a refund automatically.")
    public OrderDetail cancel(@PathVariable UUID id,
                              @RequestHeader(value = GUEST_TOKEN_HEADER, required = false) String guestToken,
                              @Valid @RequestBody(required = false) CancelRequest body) {
        return orders.cancelByCustomer(id, new OrderAccess(CurrentUser.idOrNull(), guestToken),
                body == null ? null : body.reason());
    }
}
