package com.garbigo.auth.util;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.AddressException;
import org.springframework.mail.MailAuthenticationException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/**
 * Two short descriptions of a mail failure. {@link #reason} is for the server log and says what to fix.
 * {@link #userMessage} is for the person who pressed the button and says what happened in plain words.
 * Neither ever includes the address or the password.
 */
public final class MailDiagnostics {

    private MailDiagnostics() { }

    public static String reason(Throwable error) {
        if (error == null) {
            return "unknown error";
        }
        if (isAuthentication(error)) {
            return "the mail server rejected MAIL_USERNAME or MAIL_PASSWORD. For Gmail, MAIL_USERNAME must be the "
                    + "Gmail address that created the App Password, and MAIL_PASSWORD must be that App Password "
                    + "(2-Step Verification on, then myaccount.google.com/apppasswords). It can be pasted with or "
                    + "without spaces or quotes. The normal Gmail password does not work";
        }
        Throwable root = rootOf(error);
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

    /** What to tell the person, in the situation they are in. */
    public static String userMessage(Throwable error) {
        if (error == null) {
            return "We could not send the email right now. Please try again in a few minutes.";
        }
        if (isAuthentication(error)) {
            return "We could not send the email because our email account refused to sign in. This is a set up "
                    + "problem on our side, not something you did. Please try again later, or contact support.";
        }
        if (isConnection(error)) {
            return "We could not reach the email server just now. Please check back in a few minutes and try again.";
        }
        if (isRecipientProblem(error)) {
            return "The email server did not accept that address. Please check that it is spelled correctly, or "
                    + "try another address.";
        }
        return "We could not send the email right now. Please try again in a few minutes, or contact support if it "
                + "keeps happening.";
    }

    /** Said when no mail account has been set up on the server at all. */
    public static String notConfiguredMessage() {
        return "Email sending is not set up on this server yet, so we could not send the link. "
                + "Please contact support and they will help you.";
    }

    public static boolean isAuthentication(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof MailAuthenticationException || t instanceof AuthenticationFailedException) {
                return true;
            }
        }
        return false;
    }

    private static boolean isConnection(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConnectException || t instanceof SocketTimeoutException || t instanceof UnknownHostException
                    || t.getClass().getSimpleName().contains("ConnectException")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRecipientProblem(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof AddressException || t instanceof SendFailedException) {
                return true;
            }
        }
        return false;
    }

    private static Throwable rootOf(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root;
    }
}
