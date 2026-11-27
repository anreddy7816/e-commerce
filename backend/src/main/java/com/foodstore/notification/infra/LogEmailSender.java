package com.foodstore.notification.infra;

import com.foodstore.common.util.Masking;
import com.foodstore.notification.application.EmailSender;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Development/test email adapter: logs the subject (recipient masked) and keeps messages in memory for
 * tests. Not loaded in {@code prod}, so production can't start without a real provider (intentional).
 */
@Component
@Profile("!prod")
public class LogEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LogEmailSender.class);

    public record Sent(String to, String subject, String body) {
    }

    private final List<Sent> sent = new CopyOnWriteArrayList<>();
    private volatile boolean failing;

    @Override
    public void send(String to, String subject, String textBody) {
        if (failing) {
            throw new IllegalStateException("Mock email provider is down");
        }
        sent.add(new Sent(to, subject, textBody));
        log.info("[DEV EMAIL] to {}: {}", Masking.email(to), subject);
    }

    public List<Sent> sent() {
        return List.copyOf(sent);
    }

    /** For tests. */
    public void reset() {
        sent.clear();
        failing = false;
    }

    /** For tests: simulate a provider outage. */
    public void setFailing(boolean failing) {
        this.failing = failing;
    }
}
