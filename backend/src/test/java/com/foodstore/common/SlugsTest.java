package com.foodstore.common;

import com.foodstore.common.util.Slugs;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SlugsTest {

    @Test
    void makesUrlSafeSlugs() {
        assertThat(Slugs.from("A2 Cow Ghee – 500ml!")).isEqualTo("a2-cow-ghee-500ml");
        assertThat(Slugs.from("  Dry fruits & nuts ")).isEqualTo("dry-fruits-nuts");
        assertThat(Slugs.from("Crème brûlée")).isEqualTo("creme-brulee");
        assertThat(Slugs.from("!!!")).isEqualTo("item");
    }

    @Test
    void validatesSlugs() {
        assertThat(Slugs.isValid("mango-pickle")).isTrue();
        assertThat(Slugs.isValid("Mango")).isFalse();
        assertThat(Slugs.isValid("a--b")).isFalse();
        assertThat(Slugs.isValid("-a")).isFalse();
    }

    @Test
    void appendsCounterUntilFree() {
        Set<String> taken = Set.of("ghee", "ghee-2");
        assertThat(Slugs.unique("ghee", taken::contains)).isEqualTo("ghee-3");
        assertThat(Slugs.unique("honey", taken::contains)).isEqualTo("honey");
    }
}
