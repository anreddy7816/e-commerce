package com.foodstore.inventory.api;

import com.foodstore.common.web.PageResponse;
import com.foodstore.inventory.application.InventoryService;
import com.foodstore.inventory.application.InventoryService.AdjustmentType;
import com.foodstore.inventory.application.InventoryService.BatchView;
import com.foodstore.inventory.application.InventoryService.MovementView;
import com.foodstore.inventory.application.InventoryService.ReceiveCommand;
import com.foodstore.inventory.application.InventoryService.StockRow;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/inventory")
@Tag(name = "Admin inventory", description = "Batches, stock levels, adjustments and the movement ledger")
public class AdminInventoryController {

    private static final String READ = "hasAnyAuthority('PERM_INVENTORY', 'PERM_INVENTORY_READ')";
    private static final String WRITE = "hasAuthority('PERM_INVENTORY')";

    private final InventoryService inventory;

    public AdminInventoryController(InventoryService inventory) {
        this.inventory = inventory;
    }

    public record ReceiveRequest(
            @NotNull UUID variantId,
            @NotBlank @Size(max = 40) String batchCode,
            LocalDate manufacturedOn,
            LocalDate bestBefore,
            LocalDate receivedOn,
            @PositiveOrZero BigDecimal costPrice,
            @Min(1) @Max(100000) int qty) {
    }

    public record AdjustRequest(
            @Min(-100000) @Max(100000) int qtyDelta,
            @NotNull AdjustmentType type,
            @NotBlank @Size(max = 255) String reason) {
    }

    public record BatchStatusRequest(
            @NotNull Action action,
            @NotBlank @Size(max = 255) String reason) {

        public enum Action { QUARANTINE, RELEASE }
    }

    @GetMapping
    @PreAuthorize(READ)
    @Operation(summary = "Stock per variant: on hand, reserved, sellable, short-dated, quarantined")
    public PageResponse<StockRow> stock(@RequestParam(required = false) String q,
                                        @RequestParam(defaultValue = "false") boolean lowStock,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer size) {
        return inventory.stock(q, lowStock, PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @GetMapping("/variants/{variantId}/batches")
    @PreAuthorize(READ)
    @Operation(summary = "Batches of a variant, earliest best-before first")
    public List<BatchView> batches(@PathVariable UUID variantId) {
        return inventory.batchesOf(variantId);
    }

    @GetMapping("/movements")
    @PreAuthorize(READ)
    @Operation(summary = "Stock ledger, newest first")
    public PageResponse<MovementView> movements(@RequestParam(required = false) UUID variantId,
                                                @RequestParam(required = false) UUID batchId,
                                                @RequestParam(required = false) Integer page,
                                                @RequestParam(required = false) Integer size) {
        return inventory.movements(variantId, batchId, PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @PostMapping("/batches")
    @PreAuthorize(WRITE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Receive a new batch of stock")
    public BatchView receive(@Valid @RequestBody ReceiveRequest body) {
        return inventory.receive(new ReceiveCommand(body.variantId(), body.batchCode(), body.manufacturedOn(),
                body.bestBefore(), body.receivedOn(), body.costPrice(), body.qty()));
    }

    @PostMapping("/batches/{id}/adjust")
    @PreAuthorize(WRITE)
    @Operation(summary = "Correct a count (ADJUSTMENT ±), write off damage (DAMAGE −) or restock a return (RETURN +)")
    public BatchView adjust(@PathVariable UUID id, @Valid @RequestBody AdjustRequest body) {
        return inventory.adjust(id, body.qtyDelta(), body.type(), body.reason());
    }

    @PostMapping("/batches/{id}/status")
    @PreAuthorize(WRITE)
    @Operation(summary = "Quarantine a batch (e.g. quality check or recall) or release it back to sale")
    public BatchView status(@PathVariable UUID id, @Valid @RequestBody BatchStatusRequest body) {
        return body.action() == BatchStatusRequest.Action.QUARANTINE
                ? inventory.quarantine(id, body.reason())
                : inventory.releaseQuarantine(id, body.reason());
    }
}
