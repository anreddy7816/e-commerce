package com.foodstore.customer.application;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.geo.IndianState;
import com.foodstore.common.util.PhoneNumbers;
import com.foodstore.customer.domain.Address;
import com.foodstore.customer.infra.AddressRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saved addresses of the signed-in customer. Every operation is scoped to the owner's id. */
@Service
public class AddressService {

    static final int MAX_ADDRESSES = 20;

    private final AddressRepository addresses;
    private final Clock clock;

    public AddressService(AddressRepository addresses, Clock clock) {
        this.addresses = addresses;
        this.clock = clock;
    }

    public record AddressData(String label, String fullName, String phone, String line1, String line2,
                              String landmark, String city, String stateCode, String pincode, boolean makeDefault) {
    }

    public record AddressView(UUID id, String label, String fullName, String phone, String line1, String line2,
                              String landmark, String city, String stateCode, String stateName, String pincode,
                              boolean isDefault) {

        static AddressView of(Address a) {
            return new AddressView(a.getId(), a.getLabel(), a.getFullName(), a.getPhone(), a.getLine1(),
                    a.getLine2(), a.getLandmark(), a.getCity(), a.getState().name(), a.getState().displayName(),
                    a.getPincode(), a.isDefault());
        }
    }

    @Transactional(readOnly = true)
    public List<AddressView> list(UUID userId) {
        return addresses.findByUserIdAndArchivedAtIsNullOrderByIsDefaultDescCreatedAtAsc(userId).stream()
                .map(AddressView::of).toList();
    }

    @Transactional(readOnly = true)
    public AddressView get(UUID userId, UUID addressId) {
        return AddressView.of(owned(userId, addressId));
    }

    @Transactional
    public AddressView create(UUID userId, AddressData data) {
        long existing = addresses.countByUserIdAndArchivedAtIsNull(userId);
        if (existing >= MAX_ADDRESSES) {
            throw new ApiException(ErrorCode.LIMIT_EXCEEDED, "You can save up to " + MAX_ADDRESSES + " addresses");
        }
        Address address = new Address(userId);
        apply(address, data);
        boolean makeDefault = data.makeDefault() || existing == 0;
        if (makeDefault) {
            addresses.clearDefault(userId);
        }
        address.setDefault(makeDefault);
        return AddressView.of(addresses.save(address));
    }

    @Transactional
    public AddressView update(UUID userId, UUID addressId, AddressData data) {
        Address address = owned(userId, addressId);
        apply(address, data);
        if (data.makeDefault() && !address.isDefault()) {
            addresses.clearDefault(userId);
            address = owned(userId, addressId);
            address.setDefault(true);
        }
        return AddressView.of(address);
    }

    @Transactional
    public AddressView makeDefault(UUID userId, UUID addressId) {
        owned(userId, addressId);
        addresses.clearDefault(userId);
        Address address = owned(userId, addressId);
        address.setDefault(true);
        return AddressView.of(address);
    }

    /** Archives the address; if it was the default, the oldest remaining address becomes the default. */
    @Transactional
    public void delete(UUID userId, UUID addressId) {
        Address address = owned(userId, addressId);
        boolean wasDefault = address.isDefault();
        address.archive(clock.instant());
        addresses.flush();
        if (wasDefault) {
            addresses.findByUserIdAndArchivedAtIsNullOrderByIsDefaultDescCreatedAtAsc(userId).stream()
                    .findFirst().ifPresent(a -> a.setDefault(true));
        }
    }

    private Address owned(UUID userId, UUID addressId) {
        return addresses.findByIdAndUserIdAndArchivedAtIsNull(addressId, userId).orElseThrow(ApiException::notFound);
    }

    private static void apply(Address address, AddressData d) {
        IndianState state = IndianState.fromCode(d.stateCode())
                .orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown state code"));
        address.update(trimToNull(d.label()), d.fullName().strip(), PhoneNumbers.normalize(d.phone()),
                d.line1().strip(), trimToNull(d.line2()), trimToNull(d.landmark()), d.city().strip(), state,
                d.pincode().strip());
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
