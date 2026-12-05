package com.garbigo.auth.config;

import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Transport;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Properties;

/**
 * The mail sender. Two things set it apart from the plain Spring one.
 *
 * 1. Fast. The plain sender opens a new connection for every email (connect, TLS, sign in, send, close), which costs a
 *    second or more before a single byte of the message moves. This one keeps a few connections open and reuses them, so
 *    an email normally costs one round trip. {@link #keepAlive} (run by {@link MailKeepAlive}) holds them open while mail
 *    is being sent and lets them go after ten quiet minutes. A connection the server closed is replaced and the send is
 *    tried once more, so nobody sees the difference.
 * 2. Forgiving. It knows more than one way the password could be written. When the server refuses the first form (for
 *    example with spaces), it tries the next (without them) and remembers which one worked, so a password pasted in any
 *    shape signs in.
 */
public class FallbackMailSender extends JavaMailSenderImpl {

    private static final Logger log = LoggerFactory.getLogger(FallbackMailSender.class);

    /** How many open connections are kept waiting. */
    private static final int MAX_IDLE = 4;
    /** A connection used this recently is sent on without asking the server whether it is still there. */
    private static final long TRUST_MILLIS = 5_000L;
    /** A connection nobody has used for this long is closed. */
    private static final long KEEP_MILLIS = 10L * 60_000L;
    /** A send slower than this is written to the log. */
    private static final long SLOW_MILLIS = 3_000L;

    private static final class Pooled {
        final Transport transport;
        final boolean fresh;
        volatile long lastUsed;
        volatile long lastOk;

        Pooled(Transport transport, boolean fresh) {
            this.transport = transport;
            this.fresh = fresh;
            this.lastUsed = System.currentTimeMillis();
            this.lastOk = this.lastUsed;
        }
    }

    private final Deque<Pooled> idle = new ArrayDeque<>();

    private List<String> passwords = List.of();
    private int active;

    /** The forms to try, best guess first. The first one is used straight away. */
    public synchronized void setPasswordCandidates(List<String> candidates) {
        this.passwords = candidates == null ? List.of() : List.copyOf(candidates);
        this.active = 0;
        if (!passwords.isEmpty()) {
            super.setPassword(passwords.get(0));
        }
        closeIdle();
    }

    public synchronized int candidateCount() {
        return passwords.size();
    }

    /** New settings (applied from the dashboard too) mean the open connections belong to the old ones. */
    @Override
    public void setJavaMailProperties(Properties javaMailProperties) {
        super.setJavaMailProperties(javaMailProperties);
        closeIdle();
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

    @Override
    protected void doSend(MimeMessage[] mimeMessages, Object[] originalMessages) throws MailException {
        for (MimeMessage message : mimeMessages) {
            sendOne(message);
        }
    }

    private void sendOne(MimeMessage message) {
        long started = System.currentTimeMillis();
        Address[] recipients;
        try {
            if (message.getSentDate() == null) {
                message.setSentDate(new Date());
            }
            String messageId = message.getMessageID();
            message.saveChanges();
            if (messageId != null) {
                message.setHeader("Message-ID", messageId);
            }
            Address[] all = message.getAllRecipients();
            recipients = all != null ? all : new Address[0];
        } catch (MessagingException e) {
            throw new MailSendException("The email could not be prepared", e);
        }

        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            Pooled pooled;
            try {
                pooled = attempt == 0 ? borrow() : open();
            } catch (AuthenticationFailedException e) {
                throw new MailAuthenticationException(e);
            } catch (MessagingException e) {
                throw new MailSendException("Mail server connection failed", e);
            }
            try {
                pooled.transport.sendMessage(message, recipients);
                release(pooled);
                long took = System.currentTimeMillis() - started;
                if (took > SLOW_MILLIS) {
                    log.info("MAIL: an email took {} ms to send ({}).", took,
                            pooled.fresh ? "new connection" : "reused connection");
                } else {
                    log.debug("MAIL: an email was sent in {} ms ({}).", took,
                            pooled.fresh ? "new connection" : "reused connection");
                }
                return;
            } catch (SendFailedException e) {
                // The server answered and refused the message or an address. The connection itself is fine.
                release(pooled);
                throw new MailSendException("The mail server did not accept the email", e);
            } catch (MessagingException | RuntimeException e) {
                // The connection may have been closed by the server while it sat idle. Try once on a new one.
                discard(pooled);
                last = e;
                if (pooled.fresh) {
                    break;
                }
            }
        }
        throw new MailSendException("The email could not be sent", last);
    }

    /** Connects now and keeps the connection ready, so the first email after start up is as quick as the rest. */
    public void warmUp() throws MessagingException {
        release(open());
    }

    /**
     * Run every few seconds. Asks each waiting connection whether the server still has it (this also stops the server
     * from closing it for being quiet) and closes the ones nobody has used for a long time.
     */
    public void keepAlive() {
        List<Pooled> snapshot;
        synchronized (idle) {
            snapshot = new ArrayList<>(idle);
        }
        long now = System.currentTimeMillis();
        for (Pooled pooled : snapshot) {
            boolean taken;
            synchronized (idle) {
                taken = idle.remove(pooled);
            }
            if (!taken) {
                continue;
            }
            boolean alive = false;
            if (now - pooled.lastUsed < KEEP_MILLIS) {
                try {
                    alive = pooled.transport.isConnected();
                } catch (RuntimeException ignored) {
                    alive = false;
                }
            }
            if (alive) {
                pooled.lastOk = System.currentTimeMillis();
                synchronized (idle) {
                    idle.addLast(pooled);
                }
            } else {
                discard(pooled);
            }
        }
    }

    /** Closes every waiting connection. Used when the settings change and when the service stops. */
    public void shutdown() {
        closeIdle();
    }

    private Pooled open() throws MessagingException {
        return new Pooled(connectTransport(), true);
    }

    private Pooled borrow() throws MessagingException {
        while (true) {
            Pooled pooled;
            synchronized (idle) {
                pooled = idle.pollFirst();
            }
            if (pooled == null) {
                return open();
            }
            long now = System.currentTimeMillis();
            boolean usable = now - pooled.lastOk < TRUST_MILLIS;
            if (!usable) {
                try {
                    usable = pooled.transport.isConnected();
                } catch (RuntimeException e) {
                    usable = false;
                }
            }
            if (usable) {
                return pooled;
            }
            discard(pooled);
        }
    }

    private void release(Pooled pooled) {
        long now = System.currentTimeMillis();
        pooled.lastUsed = now;
        pooled.lastOk = now;
        synchronized (idle) {
            if (idle.size() < MAX_IDLE) {
                idle.addFirst(pooled);
                return;
            }
        }
        discard(pooled);
    }

    private static void discard(Pooled pooled) {
        try {
            pooled.transport.close();
        } catch (Exception ignored) {
            // Already closed, or closing failed. Nothing more to do.
        }
    }

    private void closeIdle() {
        // Called while the object is still being built (by the parent class), before idle exists.
        if (idle == null) {
            return;
        }
        List<Pooled> drop;
        synchronized (idle) {
            drop = new ArrayList<>(idle);
            idle.clear();
        }
        for (Pooled pooled : drop) {
            discard(pooled);
        }
    }
}
