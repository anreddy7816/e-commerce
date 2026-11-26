package com.foodstore.auth.infra;

import com.foodstore.auth.domain.OtpChallenge;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<OtpChallenge> findFirstByPhoneAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(
            String phone, OtpChallenge.Purpose purpose);

    /** A new code invalidates earlier unused codes for the same phone and purpose. */
    @Modifying
    @Query("update OtpChallenge c set c.consumedAt = :now where c.phone = :phone and c.purpose = :purpose "
            + "and c.consumedAt is null")
    int invalidateOpen(String phone, OtpChallenge.Purpose purpose, Instant now);
}
