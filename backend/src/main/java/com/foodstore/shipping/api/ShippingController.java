package com.foodstore.shipping.api;

import com.foodstore.common.web.PageResponse;
import com.foodstore.shipping.application.DeliveryService;
import com.foodstore.shipping.application.DeliveryService.ImportResult;
import com.foodstore.shipping.application.DeliveryService.PincodeRow;
import com.foodstore.shipping.application.DeliveryService.RateRow;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Shipping", description = "PIN code serviceability and delivery fee configuration")
public class ShippingController {

    private final DeliveryService delivery;

    public ShippingController(DeliveryService delivery) {
        this.delivery = delivery;
    }

    public record PincodeCheckResponse(String pincode, boolean serviceable, Boolean codAvailable, String city,
                                       String stateCode, Integer deliveryDaysMin, Integer deliveryDaysMax) {
    }

    public record RateRequest(@NotBlank @Size(max = 20) String zone, @NotNull @PositiveOrZero BigDecimal minOrderValue,
                              @NotNull @PositiveOrZero BigDecimal fee, @NotNull @PositiveOrZero BigDecimal codFee) {
    }

    public record RatesRequest(@NotEmpty @Size(max = 200) List<@Valid RateRequest> rates) {
    }

    @GetMapping("/api/v1/shipping/pincodes/{pincode}")
    @Operation(summary = "Do we deliver to this PIN code? (with COD availability and estimated days)")
    public PincodeCheckResponse check(@PathVariable String pincode) {
        return delivery.destination(pincode)
                .map(d -> new PincodeCheckResponse(d.pincode(), true, d.codAvailable(), d.city(), d.stateCode(),
                        d.deliveryDaysMin(), d.deliveryDaysMax()))
                .orElse(new PincodeCheckResponse(pincode, false, null, null, null, null, null));
    }

    @GetMapping("/api/v1/admin/shipping/rates")
    @PreAuthorize("hasAuthority('PERM_SETTINGS')")
    public List<RateRow> rates() {
        return delivery.listRates();
    }

    @PutMapping("/api/v1/admin/shipping/rates")
    @PreAuthorize("hasAuthority('PERM_SETTINGS')")
    @Operation(summary = "Replace all delivery fee tiers (each zone needs a tier starting at 0)")
    public List<RateRow> replaceRates(@Valid @RequestBody RatesRequest body) {
        return delivery.replaceRates(body.rates().stream()
                .map(r -> new RateRow(r.zone(), r.minOrderValue(), r.fee(), r.codFee())).toList());
    }

    @GetMapping("/api/v1/admin/shipping/pincodes")
    @PreAuthorize("hasAuthority('PERM_SETTINGS')")
    public PageResponse<PincodeRow> pincodes(@RequestParam(required = false) String q,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size) {
        return delivery.listPincodes(q, PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @PostMapping(value = "/api/v1/admin/shipping/pincodes/import", consumes = {"text/csv", MediaType.TEXT_PLAIN_VALUE})
    @PreAuthorize("hasAuthority('PERM_SETTINGS')")
    @Operation(summary = "Upsert PIN codes from CSV: pincode,state_code,city,zone,cod_available,days_min,days_max,active")
    public ImportResult importPincodes(@RequestBody String csv) {
        return delivery.importPincodes(csv);
    }
}
