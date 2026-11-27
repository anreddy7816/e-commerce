package com.foodstore.payment.api;

import com.foodstore.common.web.PageResponse;
import com.foodstore.payment.application.RefundService;
import com.foodstore.payment.application.RefundService.RefundView;
import com.foodstore.payment.domain.Refund;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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
@RequestMapping("/api/v1/admin/refunds")
@PreAuthorize("hasAuthority('PERM_REFUNDS')")
@Tag(name = "Admin refunds")
public class AdminRefundController {

    private final RefundService refunds;

    public AdminRefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    public record CompleteRefundRequest(
            @NotBlank @Size(max = 100) String reference) {
    }

    @GetMapping
    public PageResponse<RefundView> list(@RequestParam(required = false) Refund.Status status,
                                         @RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size) {
        return refunds.list(status, PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @PostMapping("/{id}/mark-completed")
    @Operation(summary = "Record that a refund was paid out (bank/UPI reference or Razorpay refund id)",
            description = "M4 refunds are manual; sending them through the Razorpay refunds API is Phase 2.")
    public RefundView markCompleted(@PathVariable UUID id, @Valid @RequestBody CompleteRefundRequest body) {
        return refunds.markCompleted(id, body.reference());
    }
}
