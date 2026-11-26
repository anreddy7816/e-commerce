package com.foodstore.shipping.application;

import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.geo.IndianState;
import com.foodstore.common.money.Money;
import com.foodstore.common.web.PageResponse;
import com.foodstore.shipping.domain.DeliveryRate;
import com.foodstore.shipping.domain.ServiceablePincode;
import com.foodstore.shipping.infra.DeliveryRateRepository;
import com.foodstore.shipping.infra.ServiceablePincodeRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Serviceable PIN codes, delivery estimates and tiered delivery / COD fees. */
@Service
public class DeliveryService {

    private static final Pattern PINCODE = Pattern.compile("^[1-9][0-9]{5}$");
    private static final Pattern ZONE = Pattern.compile("^[A-Z0-9_]{1,20}$");
    static final int MAX_IMPORT_ROWS = 50_000;

    private final ServiceablePincodeRepository pincodes;
    private final DeliveryRateRepository rates;
    private final AuditService audit;

    public DeliveryService(ServiceablePincodeRepository pincodes, DeliveryRateRepository rates, AuditService audit) {
        this.pincodes = pincodes;
        this.rates = rates;
        this.audit = audit;
    }

    public record Destination(String pincode, String stateCode, String city, String zone, boolean codAvailable,
                              int deliveryDaysMin, int deliveryDaysMax) {
    }

    public record Fees(BigDecimal deliveryFee, BigDecimal codFee) {
    }

    public record RateRow(String zone, BigDecimal minOrderValue, BigDecimal fee, BigDecimal codFee) {
    }

    public record PincodeRow(String pincode, String stateCode, String city, String zone, boolean codAvailable,
                             int deliveryDaysMin, int deliveryDaysMax, boolean active) {
    }

    public record ImportResult(int created, int updated, List<String> errors) {
    }

    // ------------------------------------------------------------------ lookups

    /** The destination if we deliver there; empty for unknown, inactive or malformed PIN codes. */
    @Transactional(readOnly = true)
    public Optional<Destination> destination(String pincode) {
        if (pincode == null || !PINCODE.matcher(pincode.strip()).matches()) {
            return Optional.empty();
        }
        return pincodes.findById(pincode.strip()).filter(ServiceablePincode::isActive)
                .map(p -> new Destination(p.getPincode(), p.getStateCode(), p.getCity(), p.getZone(),
                        p.isCodAvailable(), p.getDeliveryDaysMin(), p.getDeliveryDaysMax()));
    }

    /**
     * Fees for a zone and order value: the tier with the highest minimum not above the order value.
     * A zone without any rate configured is treated as not serviceable (fail closed).
     */
    @Transactional(readOnly = true)
    public Fees fees(String zone, BigDecimal orderValue) {
        for (DeliveryRate r : rates.findByZoneOrderByMinOrderValueDesc(zone)) {
            if (r.getMinOrderValue().compareTo(orderValue) <= 0) {
                return new Fees(Money.round(r.getFee()), Money.round(r.getCodFee()));
            }
        }
        throw new ApiException(ErrorCode.PINCODE_NOT_SERVICEABLE, "Delivery rates are not configured for this area");
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public List<RateRow> listRates() {
        return rates.findAllByOrderByZoneAscMinOrderValueAsc().stream()
                .map(r -> new RateRow(r.getZone(), r.getMinOrderValue(), r.getFee(), r.getCodFee())).toList();
    }

    /** Replaces the whole rate table (simple to reason about; it is small). Each zone needs a tier starting at 0. */
    @Transactional
    public List<RateRow> replaceRates(List<RateRow> rows) {
        Set<String> seen = new HashSet<>();
        Set<String> zonesWithZeroTier = new HashSet<>();
        Set<String> zones = new HashSet<>();
        for (RateRow r : rows) {
            String zone = normalizeZone(r.zone());
            zones.add(zone);
            if (!seen.add(zone + "|" + r.minOrderValue().stripTrailingZeros().toPlainString())) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "Duplicate tier for zone " + zone);
            }
            if (r.minOrderValue().signum() == 0) {
                zonesWithZeroTier.add(zone);
            }
        }
        zones.removeAll(zonesWithZeroTier);
        if (!zones.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "Each zone needs a tier with minimum order value 0: " + String.join(", ", zones));
        }
        List<RateRow> before = listRates();
        rates.deleteAllInBatch();
        rates.flush();
        for (RateRow r : rows) {
            rates.save(new DeliveryRate(normalizeZone(r.zone()), Money.round(r.minOrderValue()), Money.round(r.fee()),
                    Money.round(r.codFee())));
        }
        rates.flush();
        audit.record("DELIVERY_RATES_REPLACED", "DELIVERY_RATES", null, Map.of("rows", before.size()),
                Map.of("rows", rows.size()));
        return listRates();
    }

    @Transactional(readOnly = true)
    public PageResponse<PincodeRow> listPincodes(String q, int page, int size) {
        var result = pincodes.search(q == null || q.isBlank() ? null : q.strip(),
                PageRequest.of(page, size, Sort.by("pincode")));
        return PageResponse.of(result, p -> new PincodeRow(p.getPincode(), p.getStateCode(), p.getCity(), p.getZone(),
                p.isCodAvailable(), p.getDeliveryDaysMin(), p.getDeliveryDaysMax(), p.isActive()));
    }

    /**
     * Upserts PIN codes from CSV with header
     * {@code pincode,state_code,city,zone,cod_available,days_min,days_max,active}.
     * Invalid rows are reported and skipped; valid rows are applied.
     */
    @Transactional
    public ImportResult importPincodes(String csv) {
        List<String> errors = new ArrayList<>();
        String[] lines = csv.replace("\r", "").split("\n");
        if (lines.length > MAX_IMPORT_ROWS + 1) {
            throw new ApiException(ErrorCode.LIMIT_EXCEEDED, "At most " + MAX_IMPORT_ROWS + " rows per import");
        }
        int created = 0;
        int updated = 0;
        for (int i = 1; i < lines.length; i++) {   // line 0 is the header
            String line = lines[i].strip();
            if (line.isEmpty()) {
                continue;
            }
            String[] f = line.split(",", -1);
            try {
                if (f.length < 4) {
                    throw new IllegalArgumentException("expected at least 4 columns");
                }
                String pin = f[0].strip();
                if (!PINCODE.matcher(pin).matches()) {
                    throw new IllegalArgumentException("invalid PIN code");
                }
                String state = IndianState.fromCode(f[1]).orElseThrow(
                        () -> new IllegalArgumentException("unknown state code")).name();
                String city = f[2].strip().isEmpty() ? null : f[2].strip();
                String zone = normalizeZone(f[3]);
                boolean cod = f.length <= 4 || f[4].isBlank() || Boolean.parseBoolean(f[4].strip());
                int min = f.length <= 5 || f[5].isBlank() ? 2 : Integer.parseInt(f[5].strip());
                int max = f.length <= 6 || f[6].isBlank() ? 7 : Integer.parseInt(f[6].strip());
                boolean active = f.length <= 7 || f[7].isBlank() || Boolean.parseBoolean(f[7].strip());
                if (min < 1 || max < min) {
                    throw new IllegalArgumentException("invalid delivery days");
                }
                Optional<ServiceablePincode> existing = pincodes.findById(pin);
                ServiceablePincode p = existing.orElseGet(() -> new ServiceablePincode(pin));
                p.update(state, city, zone, cod, min, max, active);
                pincodes.save(p);
                if (existing.isPresent()) {
                    updated++;
                } else {
                    created++;
                }
            } catch (RuntimeException e) {
                if (errors.size() < 100) {
                    errors.add("Line " + (i + 1) + ": " + (e instanceof ApiException ? e.getMessage()
                            : e instanceof NumberFormatException ? "invalid number" : e.getMessage()));
                }
            }
        }
        audit.record("PINCODES_IMPORTED", "SERVICEABLE_PINCODES", null, null,
                Map.of("created", created, "updated", updated, "errors", errors.size()));
        return new ImportResult(created, updated, errors);
    }

    private static String normalizeZone(String zone) {
        String z = zone == null ? "" : zone.strip().toUpperCase(Locale.ROOT);
        if (!ZONE.matcher(z).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Zone must be 1–20 letters, digits or '_'");
        }
        return z;
    }
}
