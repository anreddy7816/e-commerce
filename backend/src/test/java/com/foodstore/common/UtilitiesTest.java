package com.foodstore.common;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.persistence.Uuids;
import com.foodstore.common.util.Hashing;
import com.foodstore.common.util.Masking;
import com.foodstore.common.util.PhoneNumbers;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UtilitiesTest {

    @ParameterizedTest
    @ValueSource(strings = {"9876543210", "09876543210", "+919876543210", "+91 98765 43210", "91-9876543210",
            "(987) 654-3210"})
    void normalisesIndianMobileNumbers(String input) {
        assertThat(PhoneNumbers.normalize(input)).isEqualTo("+919876543210");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "12345", "5876543210", "98765432101", "+449876543210", "abcdefghij"})
    void rejectsInvalidNumbers(String input) {
        assertThatThrownBy(() -> PhoneNumbers.normalize(input)).isInstanceOf(ApiException.class);
    }

    @Test
    void masksPersonalData() {
        assertThat(Masking.phone("+919876543210")).isEqualTo("+91******3210");
        assertThat(Masking.email("priya@example.com")).isEqualTo("p****@example.com");
        assertThat(Masking.email(null)).isEqualTo("****");
    }

    @Test
    void uuidV7IsVersion7VariantIetfUniqueAndTimeOrdered() throws Exception {
        Set<UUID> seen = new HashSet<>();
        UUID previous = null;
        for (int i = 0; i < 1000; i++) {
            UUID u = Uuids.v7();
            assertThat(u.version()).isEqualTo(7);
            assertThat(u.variant()).isEqualTo(2);
            assertThat(seen.add(u)).isTrue();
            if (i % 100 == 0) {
                if (previous != null) {
                    assertThat(u.getMostSignificantBits() >>> 16)
                            .isGreaterThanOrEqualTo(previous.getMostSignificantBits() >>> 16);
                }
                previous = u;
                Thread.sleep(2);
            }
        }
    }

    @Test
    void hashingHelpers() {
        assertThat(Hashing.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(Hashing.constantTimeEquals("a", "a")).isTrue();
        assertThat(Hashing.constantTimeEquals("a", "b")).isFalse();
        assertThat(Hashing.constantTimeEquals(null, "b")).isFalse();
        assertThat(Hashing.randomToken(32)).hasSize(43);
        assertThat(Hashing.randomDigits(6)).matches("\\d{6}");
    }
}
