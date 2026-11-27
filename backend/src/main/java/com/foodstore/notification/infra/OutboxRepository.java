package com.foodstore.notification.infra;

import com.foodstore.notification.domain.OutboxMessage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface OutboxRepository extends JpaRepository<OutboxMessage, UUID> {

    boolean existsByDedupeKey(String dedupeKey);

    List<OutboxMessage> findByDedupeKeyStartingWithAndStatus(String dedupeKeyPrefix, OutboxMessage.Status status);

    @Modifying
    @Query("delete from OutboxMessage m where m.dedupeKey like concat(:prefix, '%') "
            + "and m.status = com.foodstore.notification.domain.OutboxMessage.Status.HELD")
    int deleteHeld(String prefix);

    /** Due messages, row-locked; rows another dispatcher is already working on are skipped. */
    @Query(value = """
            SELECT * FROM notification_outbox
            WHERE status IN ('PENDING', 'FAILED') AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxMessage> lockDue(Instant now, int limit);
}
