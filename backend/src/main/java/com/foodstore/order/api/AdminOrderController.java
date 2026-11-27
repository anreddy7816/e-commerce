package com.foodstore.order.api;

import com.foodstore.common.web.PageResponse;
import com.foodstore.order.application.OrderService;
import com.foodstore.order.application.OrderService.AdminFilter;
import com.foodstore.order.application.OrderViews.AdminOrderDetail;
import com.foodstore.order.application.OrderViews.OrderSummary;
import com.foodstore.order.domain.Order;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/orders")
@Tag(name = "Admin orders")
public class AdminOrderController {

    private final OrderService orders;

    public AdminOrderController(OrderService orders) {
        this.orders = orders;
    }

    public record AdminCancelRequest(Order.CancelReason reason, @Size(max = 500) String note) {
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('PERM_ORDERS', 'PERM_ORDERS_READ')")
    @Operation(summary = "Search orders by status dimensions, payment method, date range (placedAt) and q "
            + "(exact order number, phone in +91 format, or email)")
    public PageResponse<OrderSummary> list(@RequestParam(required = false) Order.Status status,
                                           @RequestParam(required = false) Order.PaymentStatus paymentStatus,
                                           @RequestParam(required = false) Order.PaymentMethod paymentMethod,
                                           @RequestParam(required = false) Order.FulfillmentStatus fulfillmentStatus,
                                           @RequestParam(required = false) Instant from,
                                           @RequestParam(required = false) Instant to,
                                           @RequestParam(required = false) String q,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        return orders.adminList(new AdminFilter(status, paymentStatus, paymentMethod, fulfillmentStatus, from, to, q),
                PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('PERM_ORDERS', 'PERM_ORDERS_READ')")
    public AdminOrderDetail get(@PathVariable UUID id) {
        return orders.adminGet(id);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('PERM_ORDERS')")
    @Operation(summary = "Cancel an unpaid order, or a confirmed order that hasn't shipped",
            description = "Stock goes back to its batches, the coupon use is released, a paid order gets an "
                    + "APPROVED refund. Audited.")
    public AdminOrderDetail cancel(@PathVariable UUID id, @Valid @RequestBody AdminCancelRequest body) {
        return orders.cancelByAdmin(id, body.reason(), body.note());
    }
}
