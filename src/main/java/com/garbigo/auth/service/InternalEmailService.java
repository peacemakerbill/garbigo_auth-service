package com.garbigo.auth.service;

import com.garbigo.auth.dto.InternalEmailRequest;
import com.garbigo.auth.model.User;
import com.garbigo.auth.repository.UserRepository;
import com.garbigo.auth.util.EmailAssets;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Sends the "notice" email on behalf of a sibling service. The sender names a user by id and never learns the address.
 * A person without an active, verified account is skipped quietly: an email problem must never break the action
 * that caused it.
 */
@Service
public class InternalEmailService {

    private static final Logger log = LoggerFactory.getLogger(InternalEmailService.class);
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final Set<String> ICONS = Set.of("check", "x", "alert", "truck", "calendar", "pin", "wallet",
            "arrow-down", "arrow-up", "swap", "card", "mail", "key", "shield", "clipboard", "user", "chat", "at",
            "users", "clock", "bin", "bell", "receipt", "refresh", "info", "gift");

    private final JavaMailSender mailSender;
    private final SpringTemplateEngine templateEngine;
    private final UserRepository userRepository;

    @Value("${app.url}")
    private String appUrl;

    @Value("${app.support-email:support@garbigo.com}")
    private String supportEmail;

    public InternalEmailService(JavaMailSender mailSender, SpringTemplateEngine templateEngine,
                                UserRepository userRepository) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
        this.userRepository = userRepository;
    }

    public static boolean isValid(InternalEmailRequest r) {
        return r != null && notBlank(r.userId()) && notBlank(r.subject()) && notBlank(r.message());
    }

    @Async("securityTaskExecutor")
    public void emailUser(InternalEmailRequest request) {
        try {
            User user = userRepository.findById(request.userId()).orElse(null);
            if (user == null || user.getEmail() == null || !user.isActive() || !user.isVerified() || user.isArchived()) {
                log.debug("Notice email skipped: user {} cannot receive email", request.userId());
                return;
            }
            Context ctx = new Context();
            ctx.setVariable("subject", "Garbigo - " + request.subject());
            ctx.setVariable("eyebrow", "Notification");
            ctx.setVariable("title", notBlank(request.title()) ? request.title() : request.subject());
            ctx.setVariable("message", request.message());
            ctx.setVariable("name", user.getFirstName() == null || user.getFirstName().isBlank() ? "there" : user.getFirstName());
            ctx.setVariable("email", user.getEmail());
            ctx.setVariable("tone", "success");
            ctx.setVariable("icon", iconName(request.icon()));
            ctx.setVariable("details", request.details() == null ? null : new LinkedHashMap<>(request.details()));
            if (notBlank(request.buttonLabel()) && notBlank(request.buttonPath())) {
                ctx.setVariable("buttonLabel", request.buttonLabel());
                ctx.setVariable("buttonUrl", appUrl + (request.buttonPath().startsWith("/") ? "" : "/") + request.buttonPath());
            }
            ctx.setVariable("appUrl", appUrl);
            ctx.setVariable("supportEmail", supportEmail);
            ctx.setVariable("sentAt", STAMP.format(Instant.now()));

            String html = templateEngine.process("emails/notice", ctx);
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = EmailAssets.helper(message);
            helper.setTo(user.getEmail());
            helper.setSubject("Garbigo - " + request.subject());
            helper.setText(html, true);
            EmailAssets.attach(helper, html);
            mailSender.send(message);
        } catch (Exception e) {
            log.warn("Notice email to user {} could not be sent: {}", request.userId(), e.getMessage());
        }
    }

    private static String iconName(String requested) {
        if (requested == null || requested.isBlank()) {
            return "bell";
        }
        String trimmed = requested.trim().toLowerCase();
        if ("@".equals(trimmed)) {
            return "at";
        }
        return ICONS.contains(trimmed) ? trimmed : "bell";
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
