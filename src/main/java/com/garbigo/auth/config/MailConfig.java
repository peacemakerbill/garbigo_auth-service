package com.garbigo.auth.config;

import com.garbigo.auth.util.MailCredentials;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.mail.autoconfigure.MailProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.List;
import java.util.Properties;

/**
 * Builds the mail sender from MAIL_HOST, MAIL_PORT, MAIL_USERNAME and MAIL_PASSWORD (GMAIL_USERNAME and GMAIL_PASSWORD
 * work too). The user name and password are cleaned up first, so a password written with quotes, in groups of four with
 * spaces, or as one plain string all sign in. See {@link MailCredentials}.
 */
@Configuration
@EnableConfigurationProperties(MailProperties.class)
public class MailConfig {

    private static final Logger log = LoggerFactory.getLogger(MailConfig.class);

    @Bean
    JavaMailSender javaMailSender(MailProperties properties) {
        FallbackMailSender sender = new FallbackMailSender();

        sender.setHost(properties.getHost());
        if (properties.getPort() != null) {
            sender.setPort(properties.getPort());
        }
        sender.setProtocol(properties.getProtocol());
        if (properties.getDefaultEncoding() != null) {
            sender.setDefaultEncoding(properties.getDefaultEncoding().name());
        }

        sender.setUsername(MailCredentials.cleanUsername(properties.getUsername()));
        List<String> candidates = MailCredentials.passwordCandidates(properties.getPassword(), properties.getHost());
        sender.setPasswordCandidates(candidates);
        if (candidates.size() > 1) {
            log.info("MAIL: the password has spaces in it. It will be tried with and without them, so either way of "
                    + "writing it works.");
        }

        Properties javaMailProperties = sender.getJavaMailProperties();
        properties.getProperties().forEach(javaMailProperties::setProperty);

        return sender;
    }
}
