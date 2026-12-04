package com.garbigo.auth.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Answers for the admin command centre. Counts only, no personal details. */
public final class AdminOverviewDtos {

    private AdminOverviewDtos() {
    }

    public record DayCount(LocalDate date, long count) {
    }

    public record DaySignIns(LocalDate date, long succeeded, long failed) {
    }

    /** GET /users/admin/overview */
    public record UsersOverview(
            long total,
            long active,
            long inactive,
            long archived,
            long unverified,
            Map<String, Long> byRole,
            long joinedLast7Days,
            long joinedLast30Days,
            long joinedPrevious30Days,
            List<DayCount> joinedPerDay,
            Map<String, Long> applicationsByStatus,
            long applicationsWaiting,
            Instant generatedAt) {
    }

    /** One security event, as listed on the admin security centre. */
    public record RecentEvent(String id, String type, String userId, String actorId, String ip, String detail,
                              Instant occurredAt) {
    }

    /** GET /security/admin/summary */
    public record SecuritySummary(
            long signInsLast24h,
            long failedSignInsLast24h,
            long highRiskSignInsLast7Days,
            long mediumRiskSignInsLast7Days,
            long activeSessions,
            long trustedDevices,
            Map<String, Long> eventsLast7Days,
            Map<String, Long> failureReasonsLast7Days,
            List<DaySignIns> signInsPerDay,
            List<RecentEvent> recentEvents,
            Instant generatedAt) {
    }
}
