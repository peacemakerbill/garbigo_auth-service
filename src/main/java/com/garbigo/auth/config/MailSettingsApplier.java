package com.garbigo.auth.config;

import com.garbigo.auth.settings.SettingsChangeListener;
import com.garbigo.auth.util.MailCredentials;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Puts the mail settings now in force (spring.mail.*) on the mail sender. It runs once when the service starts and again
 * every time an administrator saves or resets a mail setting on the dashboard, so a new Gmail address or App Password
 * works on the very next email, with no restart.
 */
@Component
public class MailSettingsApplier implements SettingsChangeListener {

    private static final Logger log = LoggerFactory.getLogger(MailSettingsApplier.class);

    private final JavaMailSender sender;
    private final Environment environment;

    public MailSettingsApplier(JavaMailSender sender, Environment environment) {
        this.sender = sender;
        this.environment = environment;
    }

    @Override
    public void onSettingsChanged(Set<String> keys) {
        for (String key : keys) {
            if (key.startsWith("spring.mail.")) {
                if (sender instanceof FallbackMailSender fallback) {
                    apply(fallback, environment);
                    log.info("MAIL: the mail settings were changed from the dashboard and are in use now.");
                }
                return;
            }
        }
    }

    /** Reads spring.mail.* from the Environment and puts it on [sender]. */
    static void apply(FallbackMailSender sender, Environment env) {
        String host = env.getProperty("spring.mail.host");
        Integer port = env.getProperty("spring.mail.port", Integer.class);
        sender.setHost(host);
        if (port != null) {
            sender.setPort(port);
        }
        sender.setProtocol(env.getProperty("spring.mail.protocol", "smtp"));
        sender.setDefaultEncoding(env.getProperty("spring.mail.default-encoding", "UTF-8"));

        sender.setUsername(MailCredentials.cleanUsername(env.getProperty("spring.mail.username")));
        List<String> candidates = MailCredentials.passwordCandidates(env.getProperty("spring.mail.password"), host);
        sender.setPasswordCandidates(candidates);
        if (candidates.size() > 1) {
            log.info("MAIL: the password has spaces in it. It will be tried with and without them, so either way of "
                    + "writing it works.");
        }

        Properties javaMailProperties = new Properties();
        Map<String, String> extra = Binder.get(env).bind("spring.mail.properties", Bindable.mapOf(String.class, String.class))
                .orElse(Map.of());
        extra.forEach(javaMailProperties::setProperty);
        // A new Properties object makes the sender start a fresh mail session with the new values.
        sender.setJavaMailProperties(javaMailProperties);
    }
}
