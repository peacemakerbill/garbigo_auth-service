package com.garbigo.auth.config;

import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Builds the mail sender from MAIL_HOST, MAIL_PORT, MAIL_USERNAME and MAIL_PASSWORD (GMAIL_USERNAME and GMAIL_PASSWORD
 * work too). The user name and password are cleaned up first, so a password written with quotes, in groups of four with
 * spaces, or as one plain string all sign in. See {@link com.garbigo.auth.util.MailCredentials}. The same values are
 * applied again by {@link MailSettingsApplier} when an administrator changes them on the dashboard.
 */
@Configuration
public class MailConfig {

    @Bean
    JavaMailSender javaMailSender(Environment environment) {
        FallbackMailSender sender = new FallbackMailSender();
        MailSettingsApplier.apply(sender, environment);
        return sender;
    }
}
