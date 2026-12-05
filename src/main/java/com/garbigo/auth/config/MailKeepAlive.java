package com.garbigo.auth.config;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the open mail connections alive while mail is being sent, and lets them go when it goes quiet. Without it a
 * connection left idle for a few minutes is closed by the mail server and the next email pays for a new one.
 */
@Component
public class MailKeepAlive {

    private final JavaMailSender sender;

    public MailKeepAlive(JavaMailSender sender) {
        this.sender = sender;
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 20_000)
    public void keepAlive() {
        if (sender instanceof FallbackMailSender fallback) {
            try {
                fallback.keepAlive();
            } catch (RuntimeException ignored) {
                // A failed check only means the connection is replaced on the next email.
            }
        }
    }
}
