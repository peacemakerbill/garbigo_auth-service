package com.garbigo.auth.util;

import jakarta.mail.AuthenticationFailedException;
import org.springframework.mail.MailAuthenticationException;

/**
 * A short, safe reason for a mail failure, so the log says what to fix instead of only a class name.
 * Never includes the address or the password.
 */
public final class MailDiagnostics {

    private MailDiagnostics() { }

    public static String reason(Throwable error) {
        if (error == null) {
            return "unknown error";
        }
        if (isAuthentication(error)) {
            return "the mail server rejected MAIL_USERNAME or MAIL_PASSWORD. Gmail needs an App Password "
                    + "(2-Step Verification on, then a 16 letter App Password with no spaces), "
                    + "not the normal account password";
        }
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        String name = root.getClass().getSimpleName();
        if (message == null || message.isBlank()) {
            return name;
        }
        String oneLine = message.replaceAll("\\s+", " ").trim();
        if (oneLine.length() > 200) {
            oneLine = oneLine.substring(0, 200) + "...";
        }
        return name + ": " + oneLine;
    }

    public static boolean isAuthentication(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof MailAuthenticationException || t instanceof AuthenticationFailedException) {
                return true;
            }
        }
        return false;
    }
}
