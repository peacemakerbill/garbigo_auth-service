package com.garbigo.auth.controller;

import com.garbigo.auth.config.FallbackMailSender;
import com.garbigo.auth.util.MailCredentials;
import com.garbigo.auth.util.MailDiagnostics;
import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lets an administrator see whether email is set up and try it. The mail account itself is changed on the settings page
 * (Email group), and a change works on the next email with no restart. A test signs in to the mail server and, when an
 * address is given, sends a short message to it, then says in plain words what went wrong if it did not work.
 */
@RestController
@RequestMapping("/admin/mail")
public class AdminMailController {

    private static final Logger log = LoggerFactory.getLogger(AdminMailController.class);

    private final JavaMailSender mailSender;

    public AdminMailController(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        Map<String, Object> data = new LinkedHashMap<>();
        if (mailSender instanceof JavaMailSenderImpl impl) {
            String password = impl.getPassword();
            data.put("host", impl.getHost());
            data.put("port", impl.getPort());
            data.put("username", impl.getUsername());
            data.put("passwordSet", password != null && !password.isBlank());
            data.put("passwordLength", password == null ? 0 : password.replace(" ", "").length());
            data.put("configured", hasText(impl.getHost()) && hasText(impl.getUsername()) && hasText(password));
            data.put("gmail", impl.getHost() != null && impl.getHost().toLowerCase().contains("gmail"));
            if (impl instanceof FallbackMailSender fallback) {
                data.put("passwordForms", fallback.candidateCount());
            }
        } else {
            data.put("configured", true);
        }
        return ResponseEntity.ok(data);
    }

    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> test(@RequestBody(required = false) Map<String, Object> body) {
        String to = body == null || body.get("to") == null ? "" : String.valueOf(body.get("to")).trim();
        Map<String, Object> out = new LinkedHashMap<>();
        if (!(mailSender instanceof JavaMailSenderImpl impl)) {
            return answer(out, false, "The mail sender cannot be tested here.");
        }
        if (!hasText(impl.getHost()) || !hasText(impl.getUsername()) || !hasText(impl.getPassword())) {
            return answer(out, false, "Email is not set up yet. Open the Email settings, enter the Gmail address and its App "
                    + "Password, then test again.");
        }
        try {
            impl.testConnection();
        } catch (MessagingException e) {
            log.warn("MAIL TEST: {}", MailDiagnostics.reason(e));
            return answer(out, false, adminMessage(impl, e));
        }
        if (to.isEmpty()) {
            return answer(out, true, "The mail server accepted the sign in. Enter an address to send a test email to it as well.");
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(MailCredentials.cleanUsername(impl.getUsername()));
            message.setTo(to);
            message.setSubject("Garbigo email test");
            message.setText("This is a test from the Garbigo admin dashboard. Email sending works.");
            mailSender.send(message);
        } catch (RuntimeException e) {
            log.warn("MAIL TEST: {}", MailDiagnostics.reason(e));
            return answer(out, false, adminMessage(impl, e));
        }
        return answer(out, true, "A test email was sent to " + to + ". Check the inbox and the spam folder.");
    }

    private static String adminMessage(JavaMailSenderImpl impl, Throwable error) {
        if (MailDiagnostics.isAuthentication(error)) {
            String user = impl.getUsername() == null ? "" : impl.getUsername();
            boolean gmail = impl.getHost() != null && impl.getHost().toLowerCase().contains("gmail");
            String shape = impl.getPassword() == null ? 0 + "" : String.valueOf(impl.getPassword().replace(" ", "").length());
            StringBuilder sb = new StringBuilder("The mail server refused the sign in as ").append(mask(user)).append(". ")
                    .append("It was tried with the password written with and without spaces, so the way it is written is not the problem. ")
                    .append("The password itself or the address is wrong.");
            if (gmail) {
                sb.append(" For Gmail the address must be the account that created the App Password, and the password must be a ")
                        .append("16 letter App Password from myaccount.google.com/apppasswords (2-Step Verification has to be on), ")
                        .append("not the normal Gmail password. The one saved has ").append(shape).append(" characters")
                        .append("16".equals(shape) ? "." : ", and an App Password has 16.");
            }
            return sb.toString();
        }
        return MailDiagnostics.reason(error);
    }

    private static String mask(String email) {
        int at = email.indexOf('@');
        if (at < 2) {
            return email.isEmpty() ? "(no address)" : email;
        }
        return email.charAt(0) + "***" + email.substring(at);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static ResponseEntity<Map<String, Object>> answer(Map<String, Object> out, boolean success, String message) {
        out.put("success", success);
        out.put("message", message);
        return ResponseEntity.ok(out);
    }
}
