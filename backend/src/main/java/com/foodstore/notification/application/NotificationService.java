package com.foodstore.notification.application;

import com.foodstore.notification.application.MessageTemplates.Template;
import com.foodstore.notification.domain.OutboxMessage;
import com.foodstore.notification.domain.OutboxMessage.Channel;
import com.foodstore.notification.infra.OutboxRepository;
import java.time.Clock;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Queues customer messages in the outbox, inside the caller's transaction: a message exists only if the
 * change it describes committed. {@link OutboxDispatcher} sends it.
 */
@Service
public class NotificationService {

    private final OutboxRepository outbox;
    private final Clock clock;

    public NotificationService(OutboxRepository outbox, Clock clock) {
        this.outbox = outbox;
        this.clock = clock;
    }

    /** Whom to tell. Email is preferred; customers who signed up by phone only get a text. */
    public record Recipient(String email, String phone) {
    }

    /**
     * @param payload    template values; keys starting with {@code secret.} are deleted once the message is done
     * @param dedupeBase identifies the event (e.g. the order id), so the same message is never queued twice
     * @param hold       queue it but don't send until {@link #releaseHeld} (e.g. until the payment arrives)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyCustomer(Template template, Recipient to, Map<String, Object> payload, String dedupeBase,
                               boolean hold) {
        if (to.email() != null && !to.email().isBlank()) {
            enqueue(Channel.EMAIL, template, to.email(), payload, dedupeBase, hold);
        } else if (to.phone() != null && !to.phone().isBlank()) {
            enqueue(Channel.SMS, template, to.phone(), payload, dedupeBase, hold);
        }
    }

    /** @return whether a held message existed and is now queued for sending */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean releaseHeld(Template template, String dedupeBase) {
        var held = outbox.findByDedupeKeyStartingWithAndStatus(prefix(template, dedupeBase),
                OutboxMessage.Status.HELD);
        held.forEach(m -> m.release(clock.instant()));
        return !held.isEmpty();
    }

    /** Drops held messages that will never be sent (e.g. the order was cancelled before payment). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void discardHeld(Template template, String dedupeBase) {
        outbox.deleteHeld(prefix(template, dedupeBase));
    }

    private void enqueue(Channel channel, Template template, String recipient, Map<String, Object> payload,
                         String dedupeBase, boolean hold) {
        String key = prefix(template, dedupeBase) + channel.name();
        if (!outbox.existsByDedupeKey(key)) {
            OutboxMessage m = new OutboxMessage(channel, template.name(), recipient, payload, key, clock.instant());
            if (hold) {
                m.hold();
            }
            outbox.save(m);
        }
    }

    private static String prefix(Template template, String dedupeBase) {
        return template.name() + ':' + dedupeBase + ':';
    }
}
