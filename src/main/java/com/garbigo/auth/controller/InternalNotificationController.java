package com.garbigo.auth.controller;

import com.garbigo.auth.dto.InternalEmailRequest;
import com.garbigo.auth.service.InternalEmailService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Lets another Garbigo service email one of our users. The caller names the user by id and never sees the address.
 *
 * Protected by InternalApiKeyFilter (X-Internal-Api-Key header), like every /internal/** endpoint, so end users
 * cannot reach it.
 *
 * POST /internal/notifications/email
 * Body: { "userId", "subject", "title", "message", "details": {"Group": "Team"}, "buttonLabel", "buttonPath", "icon" }
 *
 * Answers 202 as soon as the email is queued. Whether it was delivered is not reported.
 */
@RestController
@RequestMapping("/internal/notifications")
public class InternalNotificationController {

    private final InternalEmailService emailService;

    public InternalNotificationController(InternalEmailService emailService) {
        this.emailService = emailService;
    }

    @PostMapping("/email")
    public ResponseEntity<Map<String, Object>> email(@RequestBody InternalEmailRequest request) {
        if (!InternalEmailService.isValid(request)) {
            return ResponseEntity.badRequest()
                    .body(Map.<String, Object>of("queued", false, "message", "userId, subject and message are required"));
        }
        emailService.emailUser(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.<String, Object>of("queued", true));
    }
}
