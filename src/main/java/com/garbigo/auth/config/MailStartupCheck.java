package com.garbigo.auth.config;

import com.garbigo.auth.util.MailDiagnostics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

/**
 * Opens one connection to the mail server when the service starts (and keeps it ready for the first email) and says plainly in the log whether sending will
 * work. Nothing is sent, and a failure never stops the service: sign up and sign in keep working, only the emails do not.
 */
@Component
public class MailStartupCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MailStartupCheck.class);

    private final JavaMailSender mailSender;

    public MailStartupCheck(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!(mailSender instanceof JavaMailSenderImpl sender)) {
            return;
        }
        String host = sender.getHost();
        String username = sender.getUsername();
        if (username == null || username.isBlank() || sender.getPassword() == null || sender.getPassword().isBlank()) {
            log.warn("MAIL: MAIL_USERNAME or MAIL_PASSWORD is empty in .env, so no email can be sent "
                    + "(verification, password reset, sign-in notices).");
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                if (sender instanceof FallbackMailSender fallback) {
                    fallback.warmUp();
                } else {
                    sender.testConnection();
                }
                log.info("MAIL: signed in to {} as {}. Emails can be sent.", host, mask(username));
            } catch (Exception e) {
                log.warn("MAIL: could not sign in to {} as {}: {}", host, mask(username), MailDiagnostics.reason(e));
            }
        });
    }

    private static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return email;
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
