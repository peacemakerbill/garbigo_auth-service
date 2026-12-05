package com.garbigo.auth.config;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.Transport;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.List;

/**
 * A mail sender that knows more than one way the password could be written. When the server refuses the first form
 * (for example with spaces), it tries the next (without them) and remembers which one worked, so a password pasted in
 * any shape signs in.
 */
public class FallbackMailSender extends JavaMailSenderImpl {

    private List<String> passwords = List.of();
    private int active;

    /** The forms to try, best guess first. The first one is used straight away. */
    public synchronized void setPasswordCandidates(List<String> candidates) {
        this.passwords = candidates == null ? List.of() : List.copyOf(candidates);
        this.active = 0;
        if (!passwords.isEmpty()) {
            super.setPassword(passwords.get(0));
        }
    }

    public synchronized int candidateCount() {
        return passwords.size();
    }

    @Override
    protected synchronized Transport connectTransport() throws MessagingException {
        if (passwords.size() < 2) {
            return super.connectTransport();
        }
        AuthenticationFailedException refused = null;
        for (int attempt = 0; attempt < passwords.size(); attempt++) {
            int index = (active + attempt) % passwords.size();
            super.setPassword(passwords.get(index));
            try {
                Transport transport = super.connectTransport();
                active = index;
                return transport;
            } catch (AuthenticationFailedException e) {
                refused = e;
            }
        }
        super.setPassword(passwords.get(active));
        throw refused;
    }
}
