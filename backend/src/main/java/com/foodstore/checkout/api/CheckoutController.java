package com.foodstore.checkout.api;

import com.foodstore.checkout.application.QuoteService;
import com.foodstore.checkout.application.QuoteService.Item;
import com.foodstore.checkout.application.QuoteService.PaymentMethod;
import com.foodstore.checkout.application.QuoteService.Quote;
import com.foodstore.checkout.application.QuoteService.QuoteRequest;
import com.foodstore.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Checkout", description = "Server-computed prices, discounts, tax and delivery charges")
public class CheckoutController {

    private final QuoteService quotes;

    public CheckoutController(QuoteService quotes) {
        this.quotes = quotes;
    }

    public record ItemRequest(@NotNull UUID variantId, @Min(1) @Max(20) int qty) {
    }

    public record AddressRequest(
            @Pattern(regexp = "^[A-Za-z]{2}$") @Schema(example = "TS") String stateCode,
            @NotNull @Pattern(regexp = "^[1-9][0-9]{5}$", message = "must be a valid 6-digit PIN code") String pincode) {
    }

    public record GuestRequest(@Email @Size(max = 254) String email, @Size(max = 20) String phone) {
    }

    public record QuoteBody(
            @NotEmpty @Size(max = 50) List<@Valid ItemRequest> items,
            @Schema(description = "A saved address (signed-in customers)") UUID shippingAddressId,
            @Valid @Schema(description = "Address entered at checkout (guests)") AddressRequest shippingAddress,
            @Pattern(regexp = "^[1-9][0-9]{5}$") @Schema(description = "PIN code only, for a cart-page estimate")
            String pincode,
            @Size(max = 30) String couponCode,
            PaymentMethod paymentMethod,
            @Valid GuestRequest guest) {
    }

    @PostMapping("/api/v1/checkout/quote")
    @Operation(summary = "Price a basket: items, discount, GST split, delivery and COD fees, grand total",
            description = "Works for guests and signed-in customers. Totals sent by clients are never used.")
    public Quote quote(@Valid @RequestBody QuoteBody body) {
        String state = body.shippingAddress() == null ? null : body.shippingAddress().stateCode();
        String pincode = body.shippingAddress() != null ? body.shippingAddress().pincode() : body.pincode();
        return quotes.quote(new QuoteRequest(
                body.items().stream().map(i -> new Item(i.variantId(), i.qty())).toList(),
                CurrentUser.idOrNull(), body.shippingAddressId(), state, pincode, body.couponCode(),
                body.paymentMethod(), body.guest() == null ? null : body.guest().phone()));
    }
}
