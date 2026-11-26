package com.foodstore.auth.infra;

import com.foodstore.auth.application.SmsSender;
import com.foodstore.common.util.Masking;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Development/test SMS adapter: writes the OTP to the log instead of sending it. Never active in the
 * {@code prod} profile, so a production deployment without a real provider fails at startup.
 */
@Component
@Profile("!prod")
public class LogSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(LogSmsSender.class);

    private final Map<String, String> lastCodes = new ConcurrentHashMap<>();

    @Override
    public void sendOtp(String phoneE164, String code) {
        lastCodes.put(phoneE164, code);
        log.info("[DEV SMS] OTP for {} is {}", Masking.phone(phoneE164), code);
    }

    /** Lets tests read the code that would have been sent. */
    public String lastCodeFor(String phoneE164) {
        return lastCodes.get(phoneE164);
    }
}
