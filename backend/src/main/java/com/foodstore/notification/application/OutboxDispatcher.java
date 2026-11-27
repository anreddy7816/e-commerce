package com.foodstore.notification.application;

import com.foodstore.common.util.Masking;
import com.foodstore.notification.domain.OutboxMessage;
import com.foodstore.notification.infra.OutboxRepository;
import java.time.Clock;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sends due outbox messages with retry and back-off; after {@link #MAX_ATTEMPTS} failures a message is DEAD
 * (kept for inspection). Runs every 30 s when scheduling is enabled; tests call {@link #dispatchDue} directly.
 */
@Service
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    public static final int MAX_ATTEMPTS = 6;
    private static final int BATCH = 50;

    private final OutboxRepository outbox;
    private final EmailSender email;
    private final TextMessageSender text;
    private final Clock clock;

    public OutboxDispatcher(OutboxRepository outbox, EmailSender email, TextMessageSender text, Clock clock) {
        this.outbox = outbox;
        this.email = email;
        this.text = text;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT20S")
    @SchedulerLock(name = "notification-outbox", lockAtMostFor = "PT5M")
    public void scheduled() {
        dispatchDue();
    }

    /** @return number of messages sent successfully */
    @Transactional
    public int dispatchDue() {
        List<OutboxMessage> due = outbox.lockDue(clock.instant(), BATCH);
        int sent = 0;
        for (OutboxMessage m : due) {
            try {
                MessageTemplates.Rendered r = MessageTemplates.render(m.getTemplate(), m.getPayload());
                switch (m.getChannel()) {
                    case EMAIL -> email.send(m.getRecipient(), r.subject(), r.body());
                    case SMS, WHATSAPP -> text.send(m.getChannel().name(), m.getRecipient(), r.shortText());
                }
                m.markSent(clock.instant());
                sent++;
            } catch (RuntimeException e) {
                m.markFailed(e.getMessage(), clock.instant(), MAX_ATTEMPTS);
                log.warn("Sending {} {} to {} failed (attempt {}): {}", m.getChannel(), m.getTemplate(),
                        m.getChannel() == OutboxMessage.Channel.EMAIL ? Masking.email(m.getRecipient())
                                : Masking.phone(m.getRecipient()), m.getAttempts(), e.getMessage());
            }
        }
        return sent;
    }
}
