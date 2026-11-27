package com.foodstore.notification.infra;

import com.foodstore.common.util.Masking;
import com.foodstore.notification.application.TextMessageSender;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Development/test SMS/WhatsApp adapter: logs (phone masked) and keeps messages for tests. Not in prod. */
@Component
@Profile("!prod")
public class LogTextMessageSender implements TextMessageSender {

    private static final Logger log = LoggerFactory.getLogger(LogTextMessageSender.class);

    public record Sent(String channel, String phone, String text) {
    }

    private final List<Sent> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(String channel, String phoneE164, String text) {
        sent.add(new Sent(channel, phoneE164, text));
        log.info("[DEV {}] to {}: {} characters", channel, Masking.phone(phoneE164), text.length());
    }

    public List<Sent> sent() {
        return List.copyOf(sent);
    }

    /** For tests. */
    public void reset() {
        sent.clear();
    }
}
