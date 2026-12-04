package com.garbigo.auth.dto;

import java.time.Instant;
import java.util.List;

/** Request and response shapes for the administrator's user management screens. */
public final class AdminUserDtos {

    private AdminUserDtos() {
    }

    /** POST /users/bulk. The action is one of activate, deactivate, verify, unverify, archive and unarchive. */
    public record BulkRequest(String action, List<String> ids) {
    }

    /** What happened to one account in a bulk request. */
    public record BulkOutcome(String id, boolean ok, String message) {
    }

    public record BulkResult(String action, int succeeded, int failed, List<BulkOutcome> outcomes) {
    }

    /** A signed in session on one of the person's devices. */
    public record SessionInfo(String id, String deviceLabel, String ip, String location, String signInMethod,
                              Instant createdAt, Instant lastSeenAt) {
    }

    /** GET /users/{id}: the account with its live sessions and recent security activity. */
    public record UserDetail(UserDto user, long activeSessions, Instant lastSeenAt, List<SessionInfo> sessions,
                             List<AdminOverviewDtos.RecentEvent> events) {
    }
}
