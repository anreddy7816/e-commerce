package com.foodstore.auth.application;

/**
 * Port for sending OTP SMS. The real provider adapter is added once the owner chooses one (MSG91, Twilio,
 * etc.); until then {@code LogSmsSender} is used outside production.
 */
public interface SmsSender {

    void sendOtp(String phoneE164, String code);
}
