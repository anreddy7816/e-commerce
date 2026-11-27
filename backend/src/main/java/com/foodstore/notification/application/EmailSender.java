package com.foodstore.notification.application;

/** Port for transactional email. A provider adapter (SMTP, SES, …) is added once the owner picks one. */
public interface EmailSender {

    void send(String to, String subject, String textBody);
}
