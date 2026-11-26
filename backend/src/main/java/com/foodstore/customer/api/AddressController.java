package com.foodstore.customer.api;

import com.foodstore.common.security.CurrentUser;
import com.foodstore.customer.application.AddressService;
import com.foodstore.customer.application.AddressService.AddressData;
import com.foodstore.customer.application.AddressService.AddressView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/addresses")
@Tag(name = "Addresses", description = "Saved delivery addresses of the signed-in customer")
public class AddressController {

    private final AddressService addressService;

    public AddressController(AddressService addressService) {
        this.addressService = addressService;
    }

    public record AddressRequest(
            @Size(max = 40) @Schema(example = "Home") String label,
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Size(max = 20) @Schema(example = "9876543210") String phone,
            @NotBlank @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @Size(max = 120) String landmark,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$") @Schema(description = "ISO 3166-2:IN code", example = "TS")
            String stateCode,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]{5}$", message = "must be a valid 6-digit PIN code") String pincode,
            boolean makeDefault) {

        AddressData toData() {
            return new AddressData(label, fullName, phone, line1, line2, landmark, city, stateCode, pincode,
                    makeDefault);
        }
    }

    public record AddressResponse(UUID id, String label, String fullName, String phone, String line1, String line2,
                                  String landmark, String city, String stateCode, String stateName, String pincode,
                                  boolean isDefault) {

        static AddressResponse of(AddressView v) {
            return new AddressResponse(v.id(), v.label(), v.fullName(), v.phone(), v.line1(), v.line2(),
                    v.landmark(), v.city(), v.stateCode(), v.stateName(), v.pincode(), v.isDefault());
        }
    }

    @GetMapping
    @Operation(summary = "List saved addresses (default first)")
    public List<AddressResponse> list() {
        return addressService.list(CurrentUser.id()).stream().map(AddressResponse::of).toList();
    }

    @GetMapping("/{id}")
    public AddressResponse get(@PathVariable UUID id) {
        return AddressResponse.of(addressService.get(CurrentUser.id(), id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add an address (the first one becomes the default)")
    public AddressResponse create(@Valid @RequestBody AddressRequest body) {
        return AddressResponse.of(addressService.create(CurrentUser.id(), body.toData()));
    }

    @PutMapping("/{id}")
    public AddressResponse update(@PathVariable UUID id, @Valid @RequestBody AddressRequest body) {
        return AddressResponse.of(addressService.update(CurrentUser.id(), id, body.toData()));
    }

    @PostMapping("/{id}/default")
    @Operation(summary = "Make this the default address")
    public AddressResponse makeDefault(@PathVariable UUID id) {
        return AddressResponse.of(addressService.makeDefault(CurrentUser.id(), id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove an address (archived; past orders are unaffected)")
    public void delete(@PathVariable UUID id) {
        addressService.delete(CurrentUser.id(), id);
    }
}
