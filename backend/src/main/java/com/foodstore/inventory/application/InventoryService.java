package com.foodstore.inventory.application;

import com.foodstore.catalog.application.VariantLookup;
import com.foodstore.catalog.application.VariantLookup.VariantInfo;
import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.security.CurrentUser;
import com.foodstore.common.settings.StoreSettings;
import com.foodstore.common.web.PageResponse;
import com.foodstore.inventory.domain.InventoryBatch;
import com.foodstore.inventory.domain.InventoryMovement;
import com.foodstore.inventory.infra.InventoryBatchRepository;
import com.foodstore.inventory.infra.InventoryMovementRepository;
import com.foodstore.inventory.infra.StockOverviewRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Receiving stock, adjustments, quarantine, expiry write-offs and stock reports. Every change is in the ledger. */
@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");
    private static final Pattern BATCH_CODE = Pattern.compile("^[A-Z0-9][A-Z0-9/_-]{0,39}$");

    private final InventoryBatchRepository batches;
    private final InventoryMovementRepository movements;
    private final StockOverviewRepository overview;
    private final VariantLookup variantLookup;
    private final StoreSettings settings;
    private final AuditService audit;
    private final Clock clock;

    public InventoryService(InventoryBatchRepository batches, InventoryMovementRepository movements,
                            StockOverviewRepository overview, VariantLookup variantLookup, StoreSettings settings,
                            AuditService audit, Clock clock) {
        this.batches = batches;
        this.movements = movements;
        this.overview = overview;
        this.variantLookup = variantLookup;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
    }

    public record ReceiveCommand(UUID variantId, String batchCode, LocalDate manufacturedOn, LocalDate bestBefore,
                                 LocalDate receivedOn, BigDecimal costPrice, int qty) {
    }

    public enum AdjustmentType { ADJUSTMENT, DAMAGE, RETURN }

    public record BatchView(UUID id, UUID variantId, String batchCode, LocalDate manufacturedOn, LocalDate bestBefore,
                            LocalDate receivedOn, BigDecimal costPrice, int qtyReceived, int qtyOnHand,
                            int qtyReserved, int qtyAvailable, String status, boolean sellable, Long daysToExpiry) {
    }

    public record MovementView(UUID id, UUID batchId, UUID variantId, String type, int qtyDelta, int reservedDelta,
                               int qtyAfter, String reason, String referenceType, String referenceId, UUID actorId,
                               Instant createdAt) {
    }

    public record StockRow(UUID variantId, String sku, String variantName, UUID productId, String productName,
                           String productStatus, String variantStatus, int lowStockThreshold, int onHand,
                           int reserved, int sellable, int shortDated, int quarantined, LocalDate nextBestBefore,
                           boolean lowStock) {
    }

    // ------------------------------------------------------------------ commands

    @Transactional
    public BatchView receive(ReceiveCommand cmd) {
        VariantInfo variant = variantLookup.find(cmd.variantId())
                .orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "Variant not found"));
        String code = cmd.batchCode().strip().toUpperCase(Locale.ROOT);
        if (!BATCH_CODE.matcher(code).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "Batch code: up to 40 letters, digits, '/', '-' or '_'");
        }
        LocalDate today = today();
        LocalDate receivedOn = cmd.receivedOn() == null ? today : cmd.receivedOn();
        if (receivedOn.isAfter(today)) {
            throw new ApiException(ErrorCode.INVALID_BATCH, "Received date can't be in the future");
        }
        if (cmd.manufacturedOn() != null && cmd.manufacturedOn().isAfter(receivedOn)) {
            throw new ApiException(ErrorCode.INVALID_BATCH, "Manufacturing date can't be after the received date");
        }
        if (cmd.bestBefore() != null) {
            if (cmd.manufacturedOn() != null && !cmd.bestBefore().isAfter(cmd.manufacturedOn())) {
                throw new ApiException(ErrorCode.INVALID_BATCH, "Best-before must be after the manufacturing date");
            }
            if (cmd.bestBefore().isBefore(today)) {
                throw new ApiException(ErrorCode.INVALID_BATCH, "This batch is already past its best-before date");
            }
        }
        if (batches.existsByVariantIdAndBatchCode(cmd.variantId(), code)) {
            throw new ApiException(ErrorCode.BATCH_ALREADY_EXISTS,
                    "Batch " + code + " already exists for " + variant.sku() + ". Adjust it instead.");
        }
        BigDecimal cost = cmd.costPrice() == null ? null : cmd.costPrice().setScale(2, RoundingMode.HALF_UP);
        InventoryBatch batch = new InventoryBatch(cmd.variantId(), code, cmd.manufacturedOn(), cmd.bestBefore(),
                receivedOn, cost, cmd.qty());
        batches.save(batch);
        movements.save(new InventoryMovement(batch, InventoryMovement.Type.RECEIPT, cmd.qty(), 0, null, null, null,
                CurrentUser.idOrNull()));
        audit.record("STOCK_RECEIVED", "INVENTORY_BATCH", batch.getId(), null, batch.auditSnapshot());
        return view(batch, today, sellableFrom(today));
    }

    @Transactional
    public BatchView adjust(UUID batchId, int delta, AdjustmentType type, String reason) {
        if (delta == 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Quantity change can't be zero");
        }
        if (type == AdjustmentType.DAMAGE && delta > 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Damage write-offs must be negative");
        }
        if (type == AdjustmentType.RETURN && delta < 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Returns must be positive");
        }
        InventoryBatch batch = batches.findByIdForUpdate(batchId).orElseThrow(ApiException::notFound);
        Map<String, Object> before = batch.auditSnapshot();
        batch.adjustOnHand(delta);
        movements.save(new InventoryMovement(batch, InventoryMovement.Type.valueOf(type.name()), delta, 0,
                reason.strip(), null, null, CurrentUser.idOrNull()));
        audit.record("STOCK_ADJUSTED", "INVENTORY_BATCH", batchId, before, withReason(batch, reason));
        LocalDate today = today();
        return view(batch, today, sellableFrom(today));
    }

    @Transactional
    public BatchView quarantine(UUID batchId, String reason) {
        InventoryBatch batch = batches.findByIdForUpdate(batchId).orElseThrow(ApiException::notFound);
        Map<String, Object> before = batch.auditSnapshot();
        batch.quarantine();
        movements.save(new InventoryMovement(batch, InventoryMovement.Type.QUARANTINE, 0, 0, reason.strip(), null,
                null, CurrentUser.idOrNull()));
        audit.record("BATCH_QUARANTINED", "INVENTORY_BATCH", batchId, before, withReason(batch, reason));
        LocalDate today = today();
        return view(batch, today, sellableFrom(today));
    }

    @Transactional
    public BatchView releaseQuarantine(UUID batchId, String reason) {
        InventoryBatch batch = batches.findByIdForUpdate(batchId).orElseThrow(ApiException::notFound);
        Map<String, Object> before = batch.auditSnapshot();
        LocalDate today = today();
        batch.releaseQuarantine(today);
        movements.save(new InventoryMovement(batch, InventoryMovement.Type.RELEASE_QUARANTINE, 0, 0, reason.strip(),
                null, null, CurrentUser.idOrNull()));
        audit.record("BATCH_RELEASED", "INVENTORY_BATCH", batchId, before, withReason(batch, reason));
        return view(batch, today, sellableFrom(today));
    }

    /**
     * Marks every batch past its best-before date as EXPIRED and writes off its unreserved units.
     * Runs daily from {@link ExpiryJob}; safe to run repeatedly.
     *
     * @return number of batches expired
     */
    @Transactional
    public int expireBatches(LocalDate today) {
        List<InventoryBatch> expired = batches.findExpiredForUpdate(today);
        for (InventoryBatch batch : expired) {
            Map<String, Object> before = batch.auditSnapshot();
            int writtenOff = batch.expire();
            movements.save(new InventoryMovement(batch, InventoryMovement.Type.WRITE_OFF_EXPIRED, -writtenOff, 0,
                    "Best-before " + batch.getBestBefore() + " passed", null, null, null));
            audit.recordAs(null, "SYSTEM", "BATCH_EXPIRED", "INVENTORY_BATCH", batch.getId(), before,
                    batch.auditSnapshot());
            if (batch.getQtyReserved() > 0) {
                log.warn("Expired batch {} still has {} units reserved for orders — check those orders",
                        batch.getId(), batch.getQtyReserved());
            }
        }
        if (!expired.isEmpty()) {
            log.info("Expired {} inventory batches (business date {})", expired.size(), today);
        }
        return expired.size();
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public PageResponse<StockRow> stock(String q, boolean lowStockOnly, int page, int size) {
        LocalDate today = today();
        var result = overview.find(q, lowStockOnly, today, sellableFrom(today), page, size);
        List<StockRow> rows = result.rows().stream().map(r -> new StockRow(r.variantId(), r.sku(), r.variantName(),
                r.productId(), r.productName(), r.productStatus(), r.variantStatus(), r.lowStockThreshold(),
                r.onHand(), r.reserved(), r.sellable(), r.shortDated(), r.quarantined(), r.nextBestBefore(),
                r.lowStock())).toList();
        return PageResponse.of(rows, page, size, result.total());
    }

    @Transactional(readOnly = true)
    public List<BatchView> batchesOf(UUID variantId) {
        LocalDate today = today();
        LocalDate sellableFrom = sellableFrom(today);
        return batches.findByVariantIdOrderByBestBeforeAscReceivedOnAsc(variantId).stream()
                .map(b -> view(b, today, sellableFrom)).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<MovementView> movements(UUID variantId, UUID batchId, int page, int size) {
        var result = movements.search(variantId, batchId,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        return PageResponse.of(result, m -> new MovementView(m.getId(), m.getBatchId(), m.getVariantId(),
                m.getType().name(), m.getQtyDelta(), m.getReservedDelta(), m.getQtyAfter(), m.getReason(),
                m.getReferenceType(), m.getReferenceId(), m.getActorId(), m.getCreatedAt()));
    }

    // ------------------------------------------------------------------ helpers

    public LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    /** Earliest best-before date that may still be sold today. */
    public LocalDate sellableFrom(LocalDate today) {
        return today.plusDays(settings.minRemainingShelfDays());
    }

    private static Map<String, Object> withReason(InventoryBatch batch, String reason) {
        Map<String, Object> m = batch.auditSnapshot();
        m.put("reason", reason);
        return m;
    }

    private static BatchView view(InventoryBatch b, LocalDate today, LocalDate sellableFrom) {
        boolean sellable = b.getStatus() == InventoryBatch.Status.ACTIVE && b.available() > 0
                && (b.getBestBefore() == null || !b.getBestBefore().isBefore(sellableFrom));
        Long days = b.getBestBefore() == null ? null
                : java.time.temporal.ChronoUnit.DAYS.between(today, b.getBestBefore());
        return new BatchView(b.getId(), b.getVariantId(), b.getBatchCode(), b.getManufacturedOn(), b.getBestBefore(),
                b.getReceivedOn(), b.getCostPrice(), b.getQtyReceived(), b.getQtyOnHand(), b.getQtyReserved(),
                b.available(), b.getStatus().name(), sellable, days);
    }
}
