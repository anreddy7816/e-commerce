package com.foodstore.notification.application;

/** Port for order SMS / WhatsApp texts (separate from OTP delivery, which lives in the auth module). */
public interface TextMessageSender {

    void send(String channel, String phoneE164, String text);
}
