package com.garbigo.auth.service;

import com.garbigo.auth.dto.ApplicationDtos.ApplicantAccount;
import com.garbigo.auth.dto.ApplicationDtos.ApplicationDetails;
import com.garbigo.auth.dto.ApplicationDtos.ApplicationResponse;
import com.garbigo.auth.dto.ApplicationDtos.DocumentView;
import com.garbigo.auth.dto.ApplicationDtos.EmergencyContactInput;
import com.garbigo.auth.dto.ApplicationDtos.IdentityCheckLine;
import com.garbigo.auth.dto.ApplicationDtos.IdentityView;
import com.garbigo.auth.dto.ApplicationDtos.InternalNoteView;
import com.garbigo.auth.dto.ApplicationDtos.ProgressView;
import com.garbigo.auth.dto.ApplicationDtos.ReferenceInput;
import com.garbigo.auth.dto.ApplicationDtos.RequirementView;
import com.garbigo.auth.dto.ApplicationDtos.StaffDetail;
import com.garbigo.auth.dto.ApplicationDtos.StaffSummary;
import com.garbigo.auth.dto.ApplicationDtos.StatusInfo;
import com.garbigo.auth.dto.ApplicationDtos.StatusInfoOption;
import com.garbigo.auth.dto.ApplicationDtos.TimelineEntry;
import com.garbigo.auth.enums.ApplicationStatus;
import com.garbigo.auth.enums.DocumentReviewStatus;
import com.garbigo.auth.enums.DocumentType;
import com.garbigo.auth.enums.IdentityDocumentType;
import com.garbigo.auth.enums.ServiceType;
import com.garbigo.auth.enums.VehicleType;
import com.garbigo.auth.idverify.IdentityCheckService;
import com.garbigo.auth.model.CollectorApplication.ApplicationDocument;
import com.garbigo.auth.model.CollectorApplication.IdentityCheck;
import com.garbigo.auth.model.CollectorApplication.IdentityReview;
import com.garbigo.auth.model.CollectorApplication.StatusHistoryEntry;
import com.garbigo.auth.model.CollectorApplication;
import com.garbigo.auth.model.User;
import com.garbigo.auth.util.Countries;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class ApplicationMapper {

    private final int maxFileMb;
    private final int reviewDays;
    private final ReapplyPolicy reapplyPolicy;
    private final IdentityCheckService identityChecks;

    public ApplicationMapper(@Value("${collector-application.max-file-mb:5}") int maxFileMb,
                             @Value("${collector-application.review-days:3}") int reviewDays,
                             ReapplyPolicy reapplyPolicy, IdentityCheckService identityChecks) {
        this.maxFileMb = maxFileMb;
        this.reviewDays = reviewDays;
        this.reapplyPolicy = reapplyPolicy;
        this.identityChecks = identityChecks;
    }

    /** One word for where the identity document stands: the hand review wins over the automatic check. */
    public static String identityState(CollectorApplication a) {
        IdentityReview review = a.getIdentityReview();
        if (review != null && review.getStatus() != null) {
            return review.getStatus();
        }
        IdentityCheck check = a.getIdentityCheck();
        if (check == null || check.getStatus() == null) {
            return "NOT_CHECKED";
        }
        return switch (check.getStatus()) {
            case "VERIFIED" -> "CHECK_PASSED";
            case "NEEDS_NUMBER" -> "NEEDS_NUMBER";
            case "MANUAL" -> "MANUAL";
            default -> "CHECK_FAILED";
        };
    }

    /**
     * Whether the identity document is in a state that allows submitting. When automatic checks run on this server the
     * applicant must have passed one, or asked for a hand check. When they do not, a team member checks by hand later.
     */
    public boolean identitySatisfied(CollectorApplication a) {
        if (!identityChecks.ready()) {
            return true;
        }
        String state = identityState(a);
        return "CHECK_PASSED".equals(state) || "MANUAL".equals(state) || "CONFIRMED".equals(state);
    }

    private static String identityLabel(String state) {
        return switch (state) {
            case "CONFIRMED" -> "Confirmed by our team";
            case "REJECTED" -> "Needs a new document";
            case "CHECK_PASSED" -> "Automatic check passed";
            case "NEEDS_NUMBER" -> "Number needed";
            case "MANUAL" -> "Waiting for a hand check";
            case "CHECK_FAILED" -> "Automatic check failed";
            default -> "Not checked yet";
        };
    }

    public IdentityView identityView(CollectorApplication a, boolean staff) {
        String state = identityState(a);
        IdentityCheck check = a.getIdentityCheck();
        IdentityReview review = a.getIdentityReview();
        List<IdentityCheckLine> lines = check == null || check.getChecks() == null ? List.of()
                : check.getChecks().stream().map(c -> new IdentityCheckLine(c.getCode(), c.getTitle(), c.isPassed(), c.getDetail())).toList();
        String message = switch (state) {
            case "CONFIRMED" -> "A team member looked at your document and confirmed it.";
            case "REJECTED" -> review != null && review.getNote() != null ? review.getNote()
                    : "Your identity document could not be confirmed. Please add a new one.";
            case "CHECK_PASSED" -> "Your document passed the automatic checks. A team member will still confirm it.";
            case "MANUAL" -> "A team member will check your document by hand.";
            case "NEEDS_NUMBER", "CHECK_FAILED" -> lines.stream().filter(l -> !l.passed()).map(IdentityCheckLine::detail)
                    .filter(d -> d != null).findFirst().orElse("The document could not be checked. Please try again.");
            default -> identityChecks.ready()
                    ? "Add the front of your document, then run the check. It takes a few seconds."
                    : "A team member will check your document by hand.";
        };
        return new IdentityView(identityChecks.ready(), state, identityLabel(state), message,
                a.getIdType() == null ? null : a.getIdType().label(),
                check == null ? mask(a.getIdNumber()) : check.getIdNumberMasked() != null ? check.getIdNumberMasked() : mask(a.getIdNumber()),
                check == null ? null : check.getExpiresAt(), check == null ? null : check.getAt(), lines,
                review == null ? null : review.getStatus(),
                review == null ? null : review.getNote(),
                staff && review != null ? review.getReviewerName() : null,
                review == null ? null : review.getAt(),
                staff && review != null ? review.isPhotoMatches() : null,
                staff && review != null ? review.isNameMatches() : null,
                staff && review != null ? review.isNumberMatches() : null,
                staff && review != null ? review.isNotExpired() : null,
                staff && review != null ? review.isLooksGenuine() : null);
    }

    public StatusInfo statusInfo(ApplicationStatus status) {
        return new StatusInfo(status.name(), status.label(), status.applicantMessage());
    }

    public ApplicationDetails toDetails(CollectorApplication a) {
        EmergencyContactInput contact = null;
        if (a.getEmergencyContact() != null) {
            contact = new EmergencyContactInput(a.getEmergencyContact().getName(),
                    a.getEmergencyContact().getRelationship(), a.getEmergencyContact().getPhone());
        }
        List<ReferenceInput> refs = a.getReferences() == null ? List.of() : a.getReferences().stream()
                .map(r -> new ReferenceInput(r.getName(), r.getRelationship(), r.getPhone()))
                .toList();
        return new ApplicationDetails(
                a.getIdType(), a.getIdNumber(), a.getTaxId(), a.getDateOfBirth(), a.getAlternatePhone(),
                a.getCountryCode(), a.getRegion(), a.getCity(), a.getPostalCode(), a.getPhysicalAddress(), a.getTimeZone(),
                a.getServiceTypes(), a.getVehicleType(), a.getVehicleRegistration(),
                a.getCapacityValue(), a.getCapacityUnit(), a.getServiceAreas(),
                a.getMaxTravelDistanceKm(), a.getHelpersCount(),
                a.getAvailableDays(), a.getShiftStart(), a.getShiftEnd(), a.getAvailableForEmergency(),
                a.getYearsOfExperience(), a.getExperienceSummary(), a.getLanguages(), a.getMotivation(),
                a.getPayoutMethod(), a.getPayoutProvider(), a.getPayoutAccountNumber(), a.getPayoutAccountName(),
                contact, refs,
                a.getAcceptedTerms(), a.getConsentToBackgroundCheck(), a.getConfirmsInfoIsTrue());
    }

    public List<RequirementView> baselineRequirements() {
        return requirements(null, Collections.emptySet(), null, List.of());
    }

    public List<RequirementView> requirementsFor(CollectorApplication a) {
        return requirements(a.getVehicleType(), a.getServiceTypes(), a.getIdType(), a.getDocuments());
    }

    private List<RequirementView> requirements(VehicleType vehicle, Set<ServiceType> services,
                                               IdentityDocumentType idType,
                                               List<ApplicationDocument> docs) {
        return DocumentRequirementRules.forApplication(vehicle, services, idType).stream().map(rule -> {
            DocumentType t = rule.type();
            ApplicationDocument existing = docs == null ? null
                    : docs.stream().filter(d -> d.getType() == t).findFirst().orElse(null);
            return new RequirementView(t, t.label(), t.description(), t.tip(), rule.required(), t.multiple(),
                    t.imageOnly() ? "JPG or PNG" : "PDF, JPG or PNG", maxFileMb,
                    existing != null, existing == null ? null : existing.getReviewStatus());
        }).toList();
    }

    public DocumentView toDocumentView(ApplicationDocument d, String fileUrl) {
        return new DocumentView(d.getId(), d.getType(), d.getType().label(), d.getFileName(), d.getMimeType(),
                d.getSizeBytes(), sizeLabel(d.getSizeBytes()), d.getDocumentNumber(), d.getExpiryDate(),
                d.getUploadedAt(), d.getReviewStatus(), d.getReviewStatus().label(), d.getReviewNote(),
                d.getReviewedByName(), d.getReviewedAt(), fileUrl);
    }

    private List<DocumentView> documentViews(CollectorApplication a, boolean staff) {
        if (a.getDocuments() == null) {
            return List.of();
        }
        return a.getDocuments().stream()
                .sorted(Comparator.comparing(ApplicationDocument::getUploadedAt,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(d -> toDocumentView(d, staff
                        ? "/collector-applications/" + a.getId() + "/documents/" + d.getId() + "/file"
                        : "/collector-applications/me/documents/" + d.getId() + "/file"))
                .toList();
    }

    private List<TimelineEntry> timeline(CollectorApplication a, boolean staff) {
        if (a.getHistory() == null) {
            return List.of();
        }
        List<TimelineEntry> list = new ArrayList<>();
        for (StatusHistoryEntry h : a.getHistory()) {
            if (h.isStaffOnly() && !staff) {
                continue;
            }
            String actor;
            if (staff) {
                actor = h.getActorName();
            } else {
                actor = "APPLICANT".equals(h.getActorType()) ? "You" : "Garbigo team";
            }
            list.add(new TimelineEntry(h.getToStatus(), h.getEventType() == null ? "STATUS" : h.getEventType(),
                    h.getTitle(), h.getNote(), h.getItems() == null ? List.of() : h.getItems(), actor, h.getAt()));
        }
        Collections.reverse(list);
        return list;
    }

    public ApplicationResponse toApplicantResponse(CollectorApplication a) {
        ProgressView progress = ApplicationReadiness.evaluate(a);
        ApplicationStatus s = a.getStatus();
        ReapplyPolicy.Decision reapply = reapplyPolicy.evaluate(a, Instant.now());
        return ApplicationResponse.builder()
                .id(a.getId())
                .referenceNumber(a.getReferenceNumber())
                .status(statusInfo(s))
                .editable(s.isEditable())
                .canSubmit(s.isEditable() && progress.readyToSubmit() && identitySatisfied(a))
                .canWithdraw(!s.isTerminal())
                .lastNoteFromTeam(a.getLastPublicNote())
                .corrections(a.getLastCorrections() == null ? List.of() : a.getLastCorrections())
                .canReapply(reapply.allowed())
                .reapplyAvailableAt(reapply.availableAt())
                .reapplyMessage(reapply.message())
                .attemptNumber(a.getAttemptNumber())
                .previousReferenceNumber(a.getPreviousReferenceNumber())
                .nextSteps(nextSteps(a, progress))
                .progress(progress)
                .identity(identityView(a, false))
                .applicantName(a.getApplicantName())
                .applicantEmail(a.getApplicantEmail())
                .applicantPhone(a.getApplicantPhone())
                .details(toDetails(a))
                .requirements(requirementsFor(a))
                .documents(documentViews(a, false))
                .timeline(timeline(a, false))
                .submittedAt(a.getSubmittedAt())
                .updatedAt(a.getUpdatedAt())
                .createdAt(a.getCreatedAt())
                .build();
    }

    private List<String> nextSteps(CollectorApplication a, ProgressView progress) {
        return switch (a.getStatus()) {
            case DRAFT -> progress.readyToSubmit()
                    ? (identitySatisfied(a)
                        ? List.of("Everything is filled in. Review your details, then submit your application.")
                        : List.of("Check your identity document. It takes a few seconds."))
                    : progress.missing().stream().limit(6).toList();
            case SUBMITTED, PROCESSING -> List.of(
                    "Sit tight. We usually reply within " + reviewDays + " working days.",
                    "We will email you at every step, so keep an eye on your inbox.");
            case MORE_INFO_NEEDED -> {
                List<String> steps = new ArrayList<>();
                steps.add("Read the note from our team.");
                steps.addAll(progress.missing().stream().limit(6).toList());
                steps.add("Submit your application again when you are done.");
                yield steps;
            }
            case VERIFIED -> List.of(
                    "Your details and documents are verified.",
                    "A team member will complete your approval shortly.");
            case ACCEPTED -> List.of(
                    "Your account is now a collector account.",
                    "Open the app to start receiving collection requests.");
            case REJECTED -> {
                ReapplyPolicy.Decision decision = reapplyPolicy.evaluate(a, Instant.now());
                List<String> steps = new ArrayList<>();
                steps.add("Read the note and the list of corrections from our team.");
                if (decision.allowed()) {
                    steps.add("Fix each point, then start a new application. We copy your details and verified documents for you.");
                } else if (decision.message() != null) {
                    steps.add(decision.message());
                }
                yield steps;
            }
            case WITHDRAWN -> List.of("Start a new application whenever you are ready.");
        };
    }

    public StaffSummary toStaffSummary(CollectorApplication a) {
        Set<DocumentType> required = DocumentRequirementRules.requiredTypes(a.getVehicleType(), a.getServiceTypes(), a.getIdType());
        List<ApplicationDocument> docs = a.getDocuments() == null ? List.of() : a.getDocuments();
        int verified = (int) docs.stream().filter(d -> d.getReviewStatus() == DocumentReviewStatus.VERIFIED).count();
        Long waiting = null;
        if (a.getSubmittedAt() != null && !a.getStatus().isTerminal() && a.getStatus() != ApplicationStatus.DRAFT) {
            waiting = Duration.between(a.getSubmittedAt(), Instant.now()).toDays();
        }
        return new StaffSummary(
                a.getId(), a.getReferenceNumber(), statusInfo(a.getStatus()),
                a.getApplicantName(), a.getApplicantEmail(), a.getApplicantPhone(),
                mask(a.getIdNumber()), a.getCountryCode(), Countries.nameOf(a.getCountryCode()),
                a.getRegion(), a.getCity(),
                a.getVehicleType() == null ? null : a.getVehicleType().label(),
                a.getServiceTypes() == null ? List.of()
                        : a.getServiceTypes().stream().map(ServiceType::label).toList(),
                docs.size(), verified, required.size(),
                ApplicationReadiness.evaluate(a).percent(),
                a.getAssignedToName(), waiting, identityState(a), a.getSubmittedAt(), a.getUpdatedAt());
    }

    public StaffDetail toStaffDetail(CollectorApplication a, User account, boolean canDecide, boolean canAssign,
                                     List<String> flags) {
        ProgressView progress = ApplicationReadiness.evaluate(a);
        List<String> blockers = verificationBlockers(a);
        List<InternalNoteView> notes = a.getInternalNotes() == null ? List.of() : a.getInternalNotes().stream()
                .map(n -> new InternalNoteView(n.getId(), n.getNote(), n.getAuthorName(), n.getAt()))
                .sorted(Comparator.comparing(InternalNoteView::at, Comparator.nullsLast(Comparator.<Instant>reverseOrder())))
                .toList();

        ApplicantAccount acc = null;
        if (account != null) {
            String fullName = java.util.stream.Stream.of(account.getFirstName(), account.getMiddleName(), account.getLastName())
                    .filter(p -> p != null && !p.isBlank()).collect(Collectors.joining(" "));
            acc = new ApplicantAccount(account.getId(), fullName, account.getEmail(), account.getPhoneNumber(),
                    account.getRole() == null ? null : account.getRole().name(),
                    account.getProfilePictureUrl(), account.isActive() && !account.isArchived());
        }

        return StaffDetail.builder()
                .id(a.getId())
                .referenceNumber(a.getReferenceNumber())
                .status(statusInfo(a.getStatus()))
                .account(acc)
                .details(toDetails(a))
                .progress(progress)
                .requirements(requirementsFor(a))
                .documents(documentViews(a, true))
                .allRequiredDocumentsVerified(blockers.isEmpty())
                .blockers(blockers)
                .allowedNextStatuses(!canDecide ? List.<StatusInfoOption>of() : a.getStatus().staffTargets().stream()
                        .map(s -> new StatusInfoOption(s.name(), s.label())).toList())
                .canPromote(canDecide && a.getStatus() == ApplicationStatus.VERIFIED)
                .canDecide(canDecide)
                .canAssign(canAssign && a.getStatus() != ApplicationStatus.DRAFT && !a.getStatus().isTerminal())
                .identity(identityView(a, true))
                .flags(flags == null ? List.of() : flags)
                .daysWaiting(a.getSubmittedAt() != null && !a.getStatus().isTerminal() && a.getStatus() != ApplicationStatus.DRAFT
                        ? Duration.between(a.getSubmittedAt(), Instant.now()).toDays() : null)
                .assignedToId(a.getAssignedToId())
                .assignedToName(a.getAssignedToName())
                .corrections(a.getLastCorrections() == null ? List.of() : a.getLastCorrections())
                .reapplyAllowed(a.getReapplyAllowed())
                .reapplyAvailableAt(a.getReapplyAvailableAt())
                .attemptNumber(a.getAttemptNumber())
                .previousReferenceNumber(a.getPreviousReferenceNumber())
                .timeline(timeline(a, true))
                .internalNotes(notes)
                .submissionCount(a.getSubmissionCount())
                .submittedAt(a.getSubmittedAt())
                .decidedAt(a.getDecidedAt())
                .updatedAt(a.getUpdatedAt())
                .createdAt(a.getCreatedAt())
                .build();
    }

    public List<String> verificationBlockers(CollectorApplication a) {
        List<String> blockers = new ArrayList<>();
        List<ApplicationDocument> docs = a.getDocuments() == null ? List.of() : a.getDocuments();
        for (DocumentType type : DocumentRequirementRules.requiredTypes(a.getVehicleType(), a.getServiceTypes(), a.getIdType())) {
            ApplicationDocument doc = docs.stream().filter(d -> d.getType() == type).findFirst().orElse(null);
            if (doc == null) {
                blockers.add(type.label() + " has not been uploaded");
            } else if (doc.getReviewStatus() != DocumentReviewStatus.VERIFIED) {
                blockers.add(type.label() + " is " + doc.getReviewStatus().label().toLowerCase(Locale.ENGLISH));
            }
        }
        IdentityReview review = a.getIdentityReview();
        if (review == null || !"CONFIRMED".equals(review.getStatus())) {
            blockers.add(review != null && "REJECTED".equals(review.getStatus())
                    ? "Identity document was rejected and needs a new one"
                    : "Identity has not been confirmed by a team member");
        }
        return blockers;
    }

    private static String mask(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.length() <= 4) {
            return "****";
        }
        return value.substring(0, 2) + "*".repeat(value.length() - 4) + value.substring(value.length() - 2);
    }

    private static String sizeLabel(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return Math.round(bytes / 1024.0) + " KB";
        }
        return String.format(Locale.ENGLISH, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}