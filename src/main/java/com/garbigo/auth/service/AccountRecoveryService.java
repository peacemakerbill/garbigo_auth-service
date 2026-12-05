package com.garbigo.auth.service;

import com.garbigo.auth.exception.ApiException;
import com.garbigo.auth.util.MailDiagnostics;
import com.garbigo.auth.model.Token;
import com.garbigo.auth.model.User;
import com.garbigo.auth.repository.TokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class AccountRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(AccountRecoveryService.class);

    private static final long VERIFICATION_VALID_MILLIS = 24L * 60 * 60 * 1000;
    private static final long RESET_VALID_MILLIS = 60L * 60 * 1000;

    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);

    /** How long a person who asked for a link waits to hear whether it left the server. A slower send carries on behind. */
    private static final long MAIL_WAIT_SECONDS = 8;

    private final TokenRepository tokenRepository;
    private final EmailService emailService;
    private final Executor mailExecutor;

    public AccountRecoveryService(TokenRepository tokenRepository, EmailService emailService,
                                  @Qualifier("mailTaskExecutor") Executor mailExecutor) {
        this.tokenRepository = tokenRepository;
        this.emailService = emailService;
        this.mailExecutor = mailExecutor;
    }

    public boolean sendVerificationEmail(User user) {
        if (issuedRecently(user, "VERIFICATION")) {
            return false;
        }
        tokenRepository.deleteByUserIdAndType(user.getId(), "VERIFICATION");

        String raw = UUID.randomUUID().toString();
        long expiry = System.currentTimeMillis() + VERIFICATION_VALID_MILLIS;
        save(user, raw, "VERIFICATION", expiry);

        String email = user.getEmail();
        String name = displayName(user);
        Instant expiresAt = Instant.ofEpochMilli(expiry);
        CompletableFuture.runAsync(() -> {
            try {
                emailService.sendVerificationEmail(email, name, raw, expiresAt);
            } catch (Exception e) {
                log.warn("Could not send a verification email: {}", MailDiagnostics.reason(e));
            }
        }, mailExecutor);
        return true;
    }

    public boolean sendPasswordResetEmail(User user) {
        if (issuedRecently(user, "RESET")) {
            return false;
        }
        tokenRepository.deleteByUserIdAndType(user.getId(), "RESET");

        String raw = UUID.randomUUID().toString();
        long expiry = System.currentTimeMillis() + RESET_VALID_MILLIS;
        save(user, raw, "RESET", expiry);

        String email = user.getEmail();
        String name = displayName(user);
        Instant expiresAt = Instant.ofEpochMilli(expiry);
        CompletableFuture.runAsync(() -> {
            try {
                emailService.sendResetPasswordEmail(email, name, raw, expiresAt);
            } catch (Exception e) {
                log.warn("Could not send a password reset email: {}", MailDiagnostics.reason(e));
            }
        }, mailExecutor);
        return true;
    }

    /**
     * Sends the reset link now and says what happened. Returns normally only when the email left the server.
     * Throws an {@link ApiException} with a plain message when it did not: too soon after the last one (429), or the
     * mail service could not send it (503). The unused token is removed on a failure, so trying again is not blocked.
     */
    public void sendPasswordResetEmailNow(User user) {
        deliverNow(user, "RESET", RESET_VALID_MILLIS, "password reset",
                (to, name, raw, expiresAt) -> emailService.sendResetPasswordEmail(to, name, raw, expiresAt));
    }

    /** Same as {@link #sendPasswordResetEmailNow} for the account verification link. */
    public void sendVerificationEmailNow(User user) {
        deliverNow(user, "VERIFICATION", VERIFICATION_VALID_MILLIS, "verification",
                (to, name, raw, expiresAt) -> emailService.sendVerificationEmail(to, name, raw, expiresAt));
    }

    private void deliverNow(User user, String type, long validMillis, String label, Mail mail) {
        long wait = secondsUntilAllowed(user, type);
        if (wait > 0) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "A " + label + " link was sent a moment ago. Please check your inbox and your spam folder, "
                            + "or try again in " + wait + " seconds.", wait);
        }
        if (!emailService.isConfigured()) {
            log.warn("Could not send a {} email: no mail account is set up. Fill MAIL_USERNAME and MAIL_PASSWORD in .env.",
                    label);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, MailDiagnostics.notConfiguredMessage());
        }

        tokenRepository.deleteByUserIdAndType(user.getId(), type);
        String raw = UUID.randomUUID().toString();
        long expiry = System.currentTimeMillis() + validMillis;
        save(user, raw, type, expiry);

        // The email is sent by the mail pool, not by this request. The request waits a few seconds to say whether it left
        // the server, so a wrong password or an unreachable server is still reported. A slow server never holds a person
        // for longer than that: the send carries on in the background.
        final String userId = user.getId();
        final String to = user.getEmail();
        final String name = displayName(user);
        final Instant expiresAt = Instant.ofEpochMilli(expiry);
        CompletableFuture<Void> job = CompletableFuture.runAsync(() -> {
            try {
                mail.send(to, name, raw, expiresAt);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, mailExecutor);
        try {
            job.get(MAIL_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            log.info("The {} email is taking a while to send. It carries on in the background.", label);
            job.whenComplete((done, error) -> {
                if (error != null) {
                    tokenRepository.deleteByUserIdAndType(userId, type);
                    log.warn("Could not send a {} email: {}", label, MailDiagnostics.reason(error));
                }
            });
        } catch (ExecutionException e) {
            tokenRepository.deleteByUserIdAndType(userId, type);
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("Could not send a {} email: {}", label, MailDiagnostics.reason(cause));
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, MailDiagnostics.userMessage(cause));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            tokenRepository.deleteByUserIdAndType(userId, type);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, MailDiagnostics.userMessage(e));
        }
    }

    private long secondsUntilAllowed(User user, String type) {
        return tokenRepository.findFirstByUserIdAndTypeOrderByCreatedAtDesc(user.getId(), type)
                .map(Token::getCreatedAt)
                .map(created -> Duration.between(LocalDateTime.now(), created.plus(RESEND_COOLDOWN)).getSeconds() + 1)
                .filter(seconds -> seconds > 0)
                .orElse(0L);
    }

    @FunctionalInterface
    private interface Mail {
        void send(String to, String name, String token, Instant expiresAt) throws Exception;
    }

    private boolean issuedRecently(User user, String type) {
        return tokenRepository.findFirstByUserIdAndTypeOrderByCreatedAtDesc(user.getId(), type)
                .map(Token::getCreatedAt)
                .map(created -> created.isAfter(LocalDateTime.now().minus(RESEND_COOLDOWN)))
                .orElse(false);
    }

    private void save(User user, String raw, String type, long expiry) {
        Token token = new Token();
        token.setUserId(user.getId());
        token.setToken(raw);
        token.setType(type);
        token.setExpiry(expiry);
        tokenRepository.save(token);
    }

    private String displayName(User user) {
        return user.getFirstName() != null && !user.getFirstName().isBlank() ? user.getFirstName() : "there";
    }
}
