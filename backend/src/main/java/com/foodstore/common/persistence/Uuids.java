package com.foodstore.common.persistence;

import java.security.SecureRandom;
import java.util.UUID;

/** Generates RFC 9562 UUIDv7 values: time-ordered (index friendly) and not guessable. */
public final class Uuids {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Uuids() {
    }

    public static UUID v7() {
        long millis = System.currentTimeMillis();
        byte[] rnd = new byte[10];
        RANDOM.nextBytes(rnd);

        long msb = (millis & 0xFFFFFFFFFFFFL) << 16;          // 48-bit unix ms timestamp
        msb |= 0x7000L;                                       // version 7
        msb |= ((rnd[0] & 0x0FL) << 8) | (rnd[1] & 0xFFL);    // 12 random bits

        long lsb = 0x8000000000000000L;                       // IETF variant (10xx)
        lsb |= (rnd[2] & 0x3FL) << 56;
        for (int i = 3; i < 10; i++) {
            lsb |= (rnd[i] & 0xFFL) << (8 * (9 - i));
        }
        return new UUID(msb, lsb);
    }
}
