package com.garbigo.auth.service;

import com.garbigo.auth.dto.AdminOverviewDtos.DayCount;
import com.garbigo.auth.dto.AdminOverviewDtos.DaySignIns;
import com.garbigo.auth.dto.AdminOverviewDtos.RecentEvent;
import com.garbigo.auth.dto.AdminOverviewDtos.SecuritySummary;
import com.garbigo.auth.dto.AdminOverviewDtos.UsersOverview;
import com.garbigo.auth.enums.ApplicationStatus;
import com.garbigo.auth.enums.Role;
import com.garbigo.auth.model.SecurityEvent;
import com.garbigo.auth.model.SignInRecord;
import com.garbigo.auth.model.User;
import com.garbigo.auth.model.UserDevice;
import com.garbigo.auth.model.UserSession;
import com.garbigo.auth.model.CollectorApplication;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Read only numbers for the admin command centre: the user base and the security picture. Only counts and the latest
 * security events leave this class, never passwords, tokens or personal details.
 */
@Service
public class AdminOverviewService {

    private static final int RECENT_EVENTS = 25;
    private static final Set<ApplicationStatus> WAITING = EnumSet.of(
            ApplicationStatus.SUBMITTED, ApplicationStatus.PROCESSING, ApplicationStatus.VERIFIED);

    private final MongoTemplate mongoTemplate;

    public AdminOverviewService(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    // Users

    public UsersOverview users() {
        long total = countUsers(new Criteria());
        long archived = countUsers(Criteria.where("archived").is(true));
        long active = countUsers(Criteria.where("active").is(true).and("archived").ne(true));
        long inactive = countUsers(Criteria.where("active").is(false).and("archived").ne(true));
        long unverified = countUsers(Criteria.where("verified").is(false).and("archived").ne(true));

        Map<String, Long> byRole = new LinkedHashMap<>();
        for (Role role : Role.values()) {
            byRole.put(role.name(), countUsers(Criteria.where("role").is(role).and("archived").ne(true)));
        }

        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        LocalDate from30 = today.minusDays(29);
        LocalDate from60 = today.minusDays(59);

        Query recent = new Query(Criteria.where("createdAt").gte(from60.atStartOfDay()));
        recent.fields().include("createdAt");
        Map<LocalDate, Long> perDay = new TreeMap<>();
        for (LocalDate d = from30; !d.isAfter(today); d = d.plusDays(1)) {
            perDay.put(d, 0L);
        }
        long last7 = 0;
        long last30 = 0;
        long previous30 = 0;
        for (User user : mongoTemplate.find(recent, User.class)) {
            LocalDateTime created = user.getCreatedAt();
            if (created == null) {
                continue;
            }
            LocalDate day = created.toLocalDate();
            if (!day.isBefore(from30)) {
                last30++;
                perDay.merge(day, 1L, Long::sum);
                if (!day.isBefore(today.minusDays(6))) {
                    last7++;
                }
            } else {
                previous30++;
            }
        }
        List<DayCount> joined = new ArrayList<>();
        for (Map.Entry<LocalDate, Long> e : perDay.entrySet()) {
            joined.add(new DayCount(e.getKey(), e.getValue()));
        }

        Map<String, Long> applications = new LinkedHashMap<>();
        long waiting = 0;
        for (ApplicationStatus status : ApplicationStatus.values()) {
            long count = mongoTemplate.count(new Query(Criteria.where("status").is(status)), CollectorApplication.class);
            applications.put(status.name(), count);
            if (WAITING.contains(status)) {
                waiting += count;
            }
        }
        return new UsersOverview(total, active, inactive, archived, unverified, byRole, last7, last30, previous30,
                joined, applications, waiting, Instant.now());
    }

    private long countUsers(Criteria criteria) {
        return mongoTemplate.count(new Query(criteria), User.class);
    }

    // Security

    public SecuritySummary security() {
        Instant now = Instant.now();
        Instant day = now.minus(Duration.ofHours(24));
        Instant week = now.minus(Duration.ofDays(7));
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate from14 = today.minusDays(13);

        long signIns24 = mongoTemplate.count(new Query(Criteria.where("occurredAt").gte(day)), SignInRecord.class);
        long failed24 = mongoTemplate.count(new Query(Criteria.where("occurredAt").gte(day).and("success").is(false)),
                SignInRecord.class);
        long high = mongoTemplate.count(new Query(Criteria.where("occurredAt").gte(week).and("riskLevel").is("HIGH")),
                SignInRecord.class);
        long medium = mongoTemplate.count(new Query(Criteria.where("occurredAt").gte(week).and("riskLevel").is("MEDIUM")),
                SignInRecord.class);

        long sessions = mongoTemplate.count(new Query(Criteria.where("revokedAt").is(null).and("expiresAt").gt(now)),
                UserSession.class);
        long trusted = mongoTemplate.count(new Query(Criteria.where("trusted").is(true)), UserDevice.class);

        Query signInQuery = new Query(Criteria.where("occurredAt").gte(from14.atStartOfDay(ZoneOffset.UTC).toInstant()));
        signInQuery.fields().include("occurredAt").include("success").include("failureReason");
        Map<LocalDate, long[]> perDay = new TreeMap<>();
        for (LocalDate d = from14; !d.isAfter(today); d = d.plusDays(1)) {
            perDay.put(d, new long[2]);
        }
        Map<String, Long> reasons = new LinkedHashMap<>();
        for (SignInRecord record : mongoTemplate.find(signInQuery, SignInRecord.class)) {
            if (record.getOccurredAt() == null) {
                continue;
            }
            long[] counts = perDay.get(record.getOccurredAt().atZone(ZoneOffset.UTC).toLocalDate());
            if (counts != null) {
                counts[record.isSuccess() ? 0 : 1]++;
            }
            if (!record.isSuccess() && !record.getOccurredAt().isBefore(week)) {
                String reason = record.getFailureReason() == null || record.getFailureReason().isBlank()
                        ? "UNKNOWN" : record.getFailureReason();
                reasons.merge(reason, 1L, Long::sum);
            }
        }
        List<DaySignIns> series = new ArrayList<>();
        for (Map.Entry<LocalDate, long[]> e : perDay.entrySet()) {
            series.add(new DaySignIns(e.getKey(), e.getValue()[0], e.getValue()[1]));
        }

        Query eventQuery = new Query(Criteria.where("occurredAt").gte(week));
        eventQuery.fields().include("type");
        Map<String, Long> byType = new TreeMap<>();
        for (SecurityEvent event : mongoTemplate.find(eventQuery, SecurityEvent.class)) {
            if (event.getType() != null) {
                byType.merge(event.getType().name(), 1L, Long::sum);
            }
        }

        Query latest = new Query().with(Sort.by(Sort.Direction.DESC, "occurredAt")).limit(RECENT_EVENTS);
        List<RecentEvent> recent = new ArrayList<>();
        for (SecurityEvent event : mongoTemplate.find(latest, SecurityEvent.class)) {
            recent.add(new RecentEvent(event.getId(), event.getType() == null ? null : event.getType().name(),
                    event.getUserId(), event.getActorId(), event.getIp(), event.getDetail(), event.getOccurredAt()));
        }
        return new SecuritySummary(signIns24, failed24, high, medium, sessions, trusted, byType, reasons, series,
                recent, now);
    }
}
