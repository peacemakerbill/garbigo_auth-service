package com.garbigo.auth.service;

import com.garbigo.auth.dto.ApplicationDtos.ApplicationDetails;
import com.garbigo.auth.dto.ApplicationDtos.ApplicationResponse;
import com.garbigo.auth.dto.ApplicationDtos.CountryOption;
import com.garbigo.auth.dto.ApplicationDtos.DocumentReviewRequest;
import com.garbigo.auth.dto.ApplicationDtos.EmergencyContactInput;
import com.garbigo.auth.dto.ApplicationDtos.IdentityReviewRequest;
import com.garbigo.auth.dto.ApplicationDtos.MyApplicationResponse;
import com.garbigo.auth.dto.ApplicationDtos.MyApplicationSummary;
import com.garbigo.auth.dto.ApplicationDtos.Option;
import com.garbigo.auth.dto.ApplicationDtos.OptionsView;
import com.garbigo.auth.dto.ApplicationDtos.PageResult;
import com.garbigo.auth.dto.ApplicationDtos.ReferenceInput;
import com.garbigo.auth.dto.ApplicationDtos.ReviewerView;
import com.garbigo.auth.dto.ApplicationDtos.RequirementView;
import com.garbigo.auth.dto.ApplicationDtos.StaffDetail;
import com.garbigo.auth.dto.ApplicationDtos.StaffSummary;
import com.garbigo.auth.dto.ApplicationDtos.StatsView;
import com.garbigo.auth.dto.ApplicationDtos.StatusUpdateRequest;
import com.garbigo.auth.dto.ApplicationDtos.UploadLimits;
import com.garbigo.auth.dto.ApplicationDtos.VehicleOption;
import com.garbigo.auth.enums.ApplicationStatus;
import com.garbigo.auth.enums.CapacityUnit;
import com.garbigo.auth.enums.DocumentReviewStatus;
import com.garbigo.auth.enums.DocumentType;
import com.garbigo.auth.enums.IdentityDocumentType;
import com.garbigo.auth.enums.PayoutMethod;
import com.garbigo.auth.enums.Role;
import com.garbigo.auth.enums.ServiceType;
import com.garbigo.auth.enums.VehicleType;
import com.garbigo.auth.exception.CustomException;
import com.garbigo.auth.idverify.IdVerificationResult;
import com.garbigo.auth.idverify.IdentityCheckService;
import com.garbigo.auth.model.CollectorApplication.ApplicationDocument;
import com.garbigo.auth.model.CollectorApplication.CheckLine;
import com.garbigo.auth.model.CollectorApplication.IdentityCheck;
import com.garbigo.auth.model.CollectorApplication.IdentityReview;
import com.garbigo.auth.model.CollectorApplication.InternalNote;
import com.garbigo.auth.model.CollectorApplication.StatusHistoryEntry;
import com.garbigo.auth.model.CollectorApplication;
import com.garbigo.auth.model.User;
import com.garbigo.auth.repository.CollectorApplicationRepository;
import com.garbigo.auth.repository.UserRepository;
import com.garbigo.auth.util.Countries;
import com.garbigo.auth.util.PhoneNumbers;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class CollectorApplicationService {

    private static final Logger log = LoggerFactory.getLogger(CollectorApplicationService.class);
    private static final Set<Role> STAFF_ROLES = EnumSet.of(Role.ADMIN, Role.OPERATIONS, Role.FINANCE, Role.SUPPORT);
    /** Who may review, approve, reject, return and assign. Support can look but not decide. */
    private static final Set<Role> REVIEWER_ROLES = EnumSet.of(Role.ADMIN, Role.OPERATIONS, Role.FINANCE);
    private static final Set<Role> ASSIGNER_ROLES = EnumSet.of(Role.ADMIN, Role.OPERATIONS);
    private static final List<ApplicationStatus> OPEN_STATUSES = List.of(ApplicationStatus.SUBMITTED,
            ApplicationStatus.PROCESSING, ApplicationStatus.MORE_INFO_NEEDED, ApplicationStatus.VERIFIED);
    private static final int MAX_DOCUMENTS = 20;
    private static final int MAX_OTHER_DOCUMENTS = 5;
    private static final Set<String> SORT_FIELDS =
            Set.of("createdAt", "updatedAt", "submittedAt", "referenceNumber", "status", "applicantName");

    public record SearchParams(
            String q,
            List<ApplicationStatus> statuses,
            VehicleType vehicleType,
            String country,
            String region,
            ServiceType serviceType,
            Boolean unassigned,
            String assignedTo,
            LocalDate submittedFrom,
            LocalDate submittedTo,
            String sortBy,
            String direction,
            int page,
            int size) {
    }

    public record DocumentFile(byte[] bytes, String fileName, String mimeType) {
    }

    private final CollectorApplicationRepository applications;
    private final UserRepository users;
    private final MongoTemplate mongo;
    private final DiskStorageService storage;
    private final ApplicationEmailService emails;
    private final ApplicationMapper mapper;
    private final ReapplyPolicy reapplyPolicy;
    private final IdentityCheckService identityChecks;

    @Value("${collector-application.max-file-mb:5}")
    private int maxFileMb;

    public CollectorApplicationService(CollectorApplicationRepository applications, UserRepository users,
                                       MongoTemplate mongo, DiskStorageService storage,
                                       ApplicationEmailService emails, ApplicationMapper mapper,
                                       ReapplyPolicy reapplyPolicy, IdentityCheckService identityChecks) {
        this.identityChecks = identityChecks;
        this.applications = applications;
        this.users = users;
        this.mongo = mongo;
        this.storage = storage;
        this.emails = emails;
        this.mapper = mapper;
        this.reapplyPolicy = reapplyPolicy;
    }

    // ============================== OPTIONS ==============================

    public OptionsView options() {
        return new OptionsView(
                Countries.all().stream().map(c -> new CountryOption(c.code(), c.name(), c.dialCode())).toList(),
                Arrays.stream(IdentityDocumentType.values()).map(t -> new Option(t.name(), t.label())).toList(),
                Arrays.stream(PayoutMethod.values()).map(m -> new Option(m.name(), m.label())).toList(),
                Arrays.stream(VehicleType.values())
                        .map(v -> new VehicleOption(v.name(), v.label(), v.motorized())).toList(),
                Arrays.stream(ServiceType.values()).map(s -> new Option(s.name(), s.label())).toList(),
                Arrays.stream(CapacityUnit.values()).map(u -> new Option(u.name(), u.label())).toList(),
                Arrays.stream(DayOfWeek.values())
                        .map(d -> new Option(d.name(), d.getDisplayName(TextStyle.FULL, Locale.ENGLISH))).toList(),
                Arrays.stream(ApplicationStatus.values()).map(s -> new Option(s.name(), s.label())).toList(),
                new UploadLimits(maxFileMb, "PDF, JPG or PNG"),
                mapper.baselineRequirements());
    }

    public List<RequirementView> requirements(VehicleType vehicle,
                                                                                   Set<ServiceType> services,
                                                                                   IdentityDocumentType idType) {
        CollectorApplication probe = new CollectorApplication();
        probe.setVehicleType(vehicle);
        probe.setServiceTypes(services == null ? new LinkedHashSet<>() : services);
        probe.setIdType(idType);
        return mapper.requirementsFor(probe);
    }

    // ============================== APPLICANT ==============================

    public MyApplicationResponse getMine() {
        User user = currentUser();
        Optional<CollectorApplication> latest = applications.findFirstByUserIdOrderByCreatedAtDesc(user.getId());

        if (user.getRole() == Role.COLLECTOR) {
            return new MyApplicationResponse(latest.isPresent(), false,
                    "Your account is already a collector account. You do not need to apply again.",
                    null, latest.map(CollectorApplication::getAttemptNumber).orElse(0),
                    latest.map(mapper::toApplicantResponse).orElse(null), List.of());
        }
        if (user.getRole() != Role.CLIENT) {
            return new MyApplicationResponse(false, false,
                    "Collector applications are only for customer accounts.", null, 0, null, List.of());
        }
        if (latest.isEmpty()) {
            return new MyApplicationResponse(false, true,
                    "Become a Garbigo collector. The application takes about 10 minutes, and you can save your progress and come back any time.",
                    null, 0, null, mapper.baselineRequirements());
        }
        CollectorApplication app = latest.get();
        ReapplyPolicy.Decision reapply = reapplyPolicy.evaluate(app, Instant.now());
        boolean canApply = reapply.allowed();
        String message = reapply.applicable() ? reapply.message() : app.getStatus().applicantMessage();
        return new MyApplicationResponse(true, canApply, message, reapply.availableAt(), app.getAttemptNumber(),
                mapper.toApplicantResponse(app), canApply ? mapper.baselineRequirements() : List.of());
    }

    public List<MyApplicationSummary> myHistory() {
        User user = currentUser();
        return applications.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(a -> new MyApplicationSummary(a.getId(), a.getReferenceNumber(),
                        mapper.statusInfo(a.getStatus()), a.getAttemptNumber(), a.getSubmittedAt(), a.getCreatedAt()))
                .toList();
    }

    public ApplicationResponse saveMine(ApplicationDetails input) {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication app = openOrCreateDraft(user);
        assertEditable(app);
        var oldType = app.getIdType();
        var oldNumber = app.getIdNumberKey();
        applyDetails(app, input);
        if (!Objects.equals(oldType, app.getIdType()) || !Objects.equals(oldNumber, app.getIdNumberKey())) {
            resetIdentity(app, user);
        }
        refreshApplicant(app, user);
        trackDetailsSaved(app, user);
        applications.save(app);
        return mapper.toApplicantResponse(app);
    }

    public ApplicationResponse reapply() {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication previous = applications.findFirstByUserIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new CustomException("You don't have an earlier application. Save your details to start one."));
        if (!previous.getStatus().isTerminal()) {
            throw new CustomException("You already have an application in progress. Open it to continue.");
        }
        ReapplyPolicy.Decision decision = reapplyPolicy.evaluate(previous, Instant.now());
        if (!decision.allowed()) {
            throw new CustomException(decision.message() == null
                    ? "A new application can't be started right now." : decision.message());
        }
        return mapper.toApplicantResponse(newDraft(user, previous));
    }

    public ApplicationResponse uploadMyDocument(DocumentType type, MultipartFile file, String documentNumber,
                                                LocalDate expiryDate) {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication app = latestOrThrow(user);
        assertEditable(app);

        if (expiryDate != null && expiryDate.isBefore(LocalDate.now())) {
            throw new CustomException("This document has already expired. Please upload a valid one.");
        }

        List<ApplicationDocument> docs = app.getDocuments();
        ApplicationDocument existing = type.multiple() ? null
                : docs.stream().filter(d -> d.getType() == type).findFirst().orElse(null);
        if (existing != null && existing.getReviewStatus() == DocumentReviewStatus.VERIFIED) {
            throw new CustomException("Your " + type.label()
                    + " is already verified, so there is nothing more to upload.");
        }
        if (type.multiple() && docs.stream().filter(d -> d.getType() == type).count() >= MAX_OTHER_DOCUMENTS) {
            throw new CustomException("You can add up to " + MAX_OTHER_DOCUMENTS
                    + " extra documents. Remove one before adding another.");
        }
        if (docs.size() >= MAX_DOCUMENTS && existing == null) {
            throw new CustomException("You have reached the maximum number of documents. Remove one before adding another.");
        }

        UploadedFileRules.ValidatedFile valid = UploadedFileRules.validate(file, type, maxFileMb);

        String folder = ensureStorageFolder(app);

        String storedName = type.name() + "_" + UUID.randomUUID().toString().substring(0, 8) + "." + valid.extension();
        DiskStorageService.StoredFile stored = storage.upload(folder, storedName, valid.bytes());

        ApplicationDocument doc = new ApplicationDocument();
        doc.setId(UUID.randomUUID().toString());
        doc.setType(type);
        doc.setStorageFile(stored.path());
        doc.setFileName(valid.displayName());
        doc.setMimeType(valid.mimeType());
        doc.setSizeBytes(valid.bytes().length);
        doc.setDocumentNumber(clean(documentNumber));
        doc.setExpiryDate(expiryDate);
        doc.setUploadedAt(Instant.now());
        doc.setReviewStatus(DocumentReviewStatus.PENDING);

        String oldFile = existing == null ? null : existing.getStorageFile();
        if (existing != null) {
            docs.remove(existing);
        }
        docs.add(doc);
        track(app, "DOCUMENT", (existing == null ? "Document uploaded: " : "Document replaced: ") + type.label(),
                null, null, user, "APPLICANT", false);
        if (type == DocumentType.ID_FRONT || type == DocumentType.ID_BACK) {
            resetIdentity(app, user);
        }
        applications.save(app);
        storage.deleteQuietly(oldFile);
        return mapper.toApplicantResponse(app);
    }

    public ApplicationResponse deleteMyDocument(String documentId) {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication app = latestOrThrow(user);
        assertEditable(app);
        ApplicationDocument doc = findDocument(app, documentId);
        if (doc.getReviewStatus() == DocumentReviewStatus.VERIFIED) {
            throw new CustomException("This document has already been verified, so it can't be removed.");
        }
        app.getDocuments().remove(doc);
        track(app, "DOCUMENT", "Document removed: " + doc.getType().label(), null, null, user, "APPLICANT", false);
        if (doc.getType() == DocumentType.ID_FRONT || doc.getType() == DocumentType.ID_BACK) {
            resetIdentity(app, user);
        }
        applications.save(app);
        storage.deleteQuietly(doc.getStorageFile());
        return mapper.toApplicantResponse(app);
    }

    public ApplicationResponse submit() {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication app = latestOrThrow(user);
        assertEditable(app);

        var progress = ApplicationReadiness.evaluate(app);
        if (!progress.readyToSubmit()) {
            throw new CustomException("Almost there. Before you submit: " + String.join("; ", progress.missing()) + ".");
        }
        if (idUsedElsewhere(app)) {
            throw new CustomException("This ID number is already used in another application.");
        }
        if (!mapper.identitySatisfied(app)) {
            throw new CustomException("Check your identity document before you submit. If the automatic check cannot confirm it, you can ask a team member to check it by hand.");
        }

        refreshApplicant(app, user);
        boolean resubmission = app.getStatus() == ApplicationStatus.MORE_INFO_NEEDED;
        if (app.getSubmittedAt() == null) {
            app.setSubmittedAt(Instant.now());
        }
        app.setSubmissionCount(app.getSubmissionCount() + 1);
        app.setLastPublicNote(null);
        app.setLastCorrections(new ArrayList<>());
        moveTo(app, ApplicationStatus.SUBMITTED, resubmission ? "Resubmitted with updates" : "Application submitted",
                null, user, "APPLICANT");
        applications.save(app);
        notifyApplicant(app, ApplicationStatus.SUBMITTED, null, null);
        if (resubmission && app.getAssignedToId() != null) {
            users.findById(app.getAssignedToId()).ifPresent(reviewer ->
                    CompletableFuture.runAsync(() -> emails.sendStaffResubmitted(app, reviewer.getEmail(),
                            reviewer.getFirstName())));
        }
        return mapper.toApplicantResponse(app);
    }

    public ApplicationResponse withdraw(String reason) {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication app = latestOrThrow(user);
        if (app.getStatus().isTerminal()) {
            throw new CustomException("This application is already closed.");
        }
        moveTo(app, ApplicationStatus.WITHDRAWN, "Application withdrawn", clean(reason), user, "APPLICANT");
        app.setDecidedAt(Instant.now());
        applications.save(app);
        notifyApplicant(app, ApplicationStatus.WITHDRAWN, null, null);
        return mapper.toApplicantResponse(app);
    }

    public DocumentFile openMyDocument(String documentId) {
        User user = currentUser();
        CollectorApplication app = applications.findFirstByUserIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new CustomException("You don't have an application yet."));
        ApplicationDocument doc = findDocument(app, documentId);
        return new DocumentFile(storage.download(doc.getStorageFile()), doc.getFileName(), doc.getMimeType());
    }

    public ApplicationResponse checkMyIdentity(String typedNumber) {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication app = latestOrThrow(user);
        assertEditable(app);
        if (app.getIdentityReview() != null && "CONFIRMED".equals(app.getIdentityReview().getStatus())) {
            throw new CustomException("Your identity has already been confirmed by our team.");
        }
        if (app.getIdType() == null) {
            throw new CustomException("Choose the type of ID you will use first.");
        }
        ApplicationDocument front = documentOfType(app, DocumentType.ID_FRONT);
        if (front == null) {
            throw new CustomException("Upload the front of your ID document first.");
        }
        ApplicationDocument back = documentOfType(app, DocumentType.ID_BACK);
        String typed = clean(typedNumber);
        if (typed == null) {
            typed = app.getIdNumber();
        }

        IdVerificationResult result = identityChecks.check(user.getId(), user.getFirstName(), user.getLastName(),
                app.getIdType(), storage.download(front.getStorageFile()),
                back == null ? null : storage.download(back.getStorageFile()), typed,
                key -> holdersOfKey(user.getId(), key));

        IdentityCheck check = new IdentityCheck();
        check.setStatus(result.status());
        check.setIdType(result.idType());
        check.setIdNumberMasked(result.idNumberMasked());
        check.setExpiresAt(result.expiresAt());
        check.setAt(Instant.now());
        List<CheckLine> lines = new ArrayList<>();
        for (IdVerificationResult.Check c : result.checks()) {
            CheckLine line = new CheckLine();
            line.setCode(c.code());
            line.setTitle(c.title());
            line.setPassed(c.passed());
            line.setDetail(c.detail());
            lines.add(line);
        }
        check.setChecks(lines);
        app.setIdentityCheck(check);

        if (result.verified() && result.numberKey() != null) {
            String number = result.numberKey().substring(result.numberKey().indexOf(':') + 1);
            if (app.getIdNumber() == null || !number.equals(keyOf(app.getIdNumber()))) {
                app.setIdNumber(number);
            }
            app.setIdNumberKey(number);
        }
        List<String> failed = lines.stream().filter(l -> !l.isPassed()).map(CheckLine::getTitle).toList();
        track(app, "IDENTITY", result.verified() ? "Identity document passed the automatic check"
                        : "Identity document did not pass the automatic check", null, failed, user, "APPLICANT", false);
        applications.save(app);
        return mapper.toApplicantResponse(app);
    }

    public ApplicationResponse requestManualIdentityCheck() {
        User user = currentUser();
        assertCanApply(user);
        CollectorApplication app = latestOrThrow(user);
        assertEditable(app);
        IdentityCheck check = app.getIdentityCheck();
        if (check == null || !("REJECTED".equals(check.getStatus()) || "NEEDS_NUMBER".equals(check.getStatus()))) {
            throw new CustomException("Run the automatic check first. If it cannot confirm your document, you can ask for a hand check.");
        }
        check.setStatus("MANUAL");
        check.setAt(Instant.now());
        track(app, "IDENTITY", "Asked for a hand check of the identity document", null, null, user, "APPLICANT", false);
        applications.save(app);
        return mapper.toApplicantResponse(app);
    }

    // ============================== STAFF ==============================

    public PageResult<StaffSummary> search(SearchParams p) {
        User staff = requireStaff();
        List<Criteria> and = new ArrayList<>();

        if (p.statuses() == null || p.statuses().isEmpty()) {
            and.add(Criteria.where("status").ne(ApplicationStatus.DRAFT));
        } else {
            and.add(Criteria.where("status").in(p.statuses()));
        }
        if (p.q() != null && !p.q().isBlank()) {
            String rx = Pattern.quote(p.q().trim());
            and.add(new Criteria().orOperator(
                    Criteria.where("applicantName").regex(rx, "i"),
                    Criteria.where("applicantEmail").regex(rx, "i"),
                    Criteria.where("applicantPhone").regex(rx, "i"),
                    Criteria.where("referenceNumber").regex(rx, "i"),
                    Criteria.where("idNumber").regex(rx, "i"),
                    Criteria.where("taxId").regex(rx, "i")));
        }
        if (p.vehicleType() != null) {
            and.add(Criteria.where("vehicleType").is(p.vehicleType()));
        }
        if (p.country() != null && !p.country().isBlank()) {
            String code = Countries.normalize(p.country());
            and.add(Criteria.where("countryCode").is(code == null ? p.country().trim() : code));
        }
        if (p.region() != null && !p.region().isBlank()) {
            and.add(Criteria.where("region").regex("^" + Pattern.quote(p.region().trim()) + "$", "i"));
        }
        if (p.serviceType() != null) {
            and.add(Criteria.where("serviceTypes").is(p.serviceType()));
        }
        if (Boolean.TRUE.equals(p.unassigned())) {
            and.add(Criteria.where("assignedToId").is(null));
        } else if (p.assignedTo() != null && !p.assignedTo().isBlank()) {
            and.add(Criteria.where("assignedToId").is("me".equalsIgnoreCase(p.assignedTo()) ? staff.getId() : p.assignedTo()));
        }
        if (p.submittedFrom() != null || p.submittedTo() != null) {
            Criteria range = Criteria.where("submittedAt");
            if (p.submittedFrom() != null) {
                range = range.gte(p.submittedFrom().atStartOfDay(ZoneOffset.UTC).toInstant());
            }
            if (p.submittedTo() != null) {
                range = range.lt(p.submittedTo().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            }
            and.add(range);
        }

        Criteria criteria = new Criteria().andOperator(and);
        String sortField = p.sortBy() != null && SORT_FIELDS.contains(p.sortBy()) ? p.sortBy() : "updatedAt";
        Sort.Direction dir = "asc".equalsIgnoreCase(p.direction()) ? Sort.Direction.ASC : Sort.Direction.DESC;
        int size = Math.min(Math.max(p.size(), 1), 100);
        int page = Math.max(p.page(), 0);

        long total = mongo.count(new Query(criteria), CollectorApplication.class);
        List<StaffSummary> content = mongo.find(
                        new Query(criteria).with(PageRequest.of(page, size, Sort.by(dir, sortField))),
                        CollectorApplication.class)
                .stream().map(mapper::toStaffSummary).toList();
        int totalPages = (int) Math.ceil(total / (double) size);
        return new PageResult<>(content, page, size, total, totalPages);
    }

    public StatsView stats() {
        requireStaff();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;
        for (ApplicationStatus s : ApplicationStatus.values()) {
            long count = applications.countByStatus(s);
            byStatus.put(s.name(), count);
            if (s != ApplicationStatus.DRAFT) {
                total += count;
            }
        }
        long unassigned = mongo.count(new Query(new Criteria().andOperator(
                Criteria.where("status").in(ApplicationStatus.SUBMITTED, ApplicationStatus.PROCESSING),
                Criteria.where("assignedToId").is(null))), CollectorApplication.class);
        long last7 = mongo.count(new Query(Criteria.where("submittedAt")
                .gte(Instant.now().minus(Duration.ofDays(7)))), CollectorApplication.class);
        CollectorApplication oldest = mongo.findOne(
                new Query(Criteria.where("status").is(ApplicationStatus.SUBMITTED))
                        .with(Sort.by(Sort.Direction.ASC, "submittedAt")).limit(1), CollectorApplication.class);
        Long oldestDays = oldest == null || oldest.getSubmittedAt() == null ? null
                : Duration.between(oldest.getSubmittedAt(), Instant.now()).toDays();
        return new StatsView(total, byStatus, byStatus.getOrDefault("SUBMITTED", 0L), unassigned, last7, oldestDays);
    }

    public StaffDetail getForStaff(String id) {
        User staff = requireStaff();
        return detail(find(id), staff);
    }

    public StaffDetail claim(String id) {
        User staff = requireReviewer();
        CollectorApplication app = find(id);
        if (app.getStatus().isTerminal() || app.getStatus() == ApplicationStatus.DRAFT) {
            throw new CustomException("This application can't be assigned right now.");
        }
        boolean newAssignee = !staff.getId().equals(app.getAssignedToId());
        app.setAssignedToId(staff.getId());
        app.setAssignedToName(displayName(staff));
        if (newAssignee) {
            track(app, "ASSIGNMENT", "Assigned to a reviewer", null, null, staff, "STAFF", false);
        }
        boolean started = app.getStatus() == ApplicationStatus.SUBMITTED;
        if (started) {
            moveTo(app, ApplicationStatus.PROCESSING, "Review started", null, staff, "STAFF");
        }
        applications.save(app);
        if (started) {
            notifyApplicant(app, ApplicationStatus.PROCESSING, null, null);
        }
        return detail(app, staff);
    }

    public StaffDetail updateStatus(String id, StatusUpdateRequest request) {
        User staff = requireReviewer();
        CollectorApplication app = find(id);
        ApplicationStatus next = request.status();
        String note = clean(request.note());

        if (next == ApplicationStatus.ACCEPTED) {
            throw new CustomException("To approve an applicant, use the Make collector action. It also switches their account to a collector account.");
        }
        if (!app.getStatus().staffCanMoveTo(next)) {
            String allowed = app.getStatus().staffTargets().stream().map(ApplicationStatus::label)
                    .collect(Collectors.joining(", "));
            throw new CustomException("This application is " + app.getStatus().label().toLowerCase(Locale.ENGLISH)
                    + " and can't be moved to " + next.label().toLowerCase(Locale.ENGLISH) + "."
                    + (allowed.isEmpty() ? "" : " You can move it to: " + allowed + "."));
        }
        List<String> staffCorrections = request.corrections() == null ? List.of() : cleanList(request.corrections());
        boolean allowReapply = request.allowReapply() == null || request.allowReapply();
        if ((next == ApplicationStatus.REJECTED || next == ApplicationStatus.MORE_INFO_NEEDED)
                && (note == null || note.length() < 10)) {
            throw new CustomException(next == ApplicationStatus.REJECTED
                    ? "Please tell the applicant why the application is not approved (at least a short sentence). They will see this note."
                    : "Please tell the applicant what they need to fix (at least a short sentence). They will see this note.");
        }
        if (next == ApplicationStatus.VERIFIED) {
            List<String> blockers = mapper.verificationBlockers(app);
            if (!blockers.isEmpty()) {
                throw new CustomException("Verify every required document first. Still open: "
                        + String.join("; ", blockers) + ".");
            }
            var progress = ApplicationReadiness.evaluate(app);
            if (!progress.readyToSubmit()) {
                throw new CustomException("The applicant's details are incomplete: "
                        + String.join("; ", progress.missing()) + ".");
            }
        }

        List<String> attention = null;
        if (next == ApplicationStatus.MORE_INFO_NEEDED || next == ApplicationStatus.REJECTED) {
            List<String> merged = new ArrayList<>(staffCorrections);
            app.getDocuments().stream()
                    .filter(d -> d.getReviewStatus() == DocumentReviewStatus.REJECTED)
                    .map(d -> d.getType().label() + (d.getReviewNote() == null ? "" : ": " + d.getReviewNote()))
                    .filter(line -> !merged.contains(line))
                    .forEach(merged::add);
            if (next == ApplicationStatus.REJECTED && allowReapply && merged.isEmpty()) {
                throw new CustomException("Please list what the applicant should correct (add at least one correction), "
                        + "or mark the decision as final so they are not invited to apply again.");
            }
            attention = merged;
            app.setLastCorrections(new ArrayList<>(merged));
        }

        moveTo(app, next, titleFor(next), note, staff, "STAFF", attention);
        app.setLastPublicNote(note);
        if (next == ApplicationStatus.REJECTED) {
            Instant decided = Instant.now();
            app.setDecidedAt(decided);
            app.setReapplyAllowed(allowReapply);
            app.setReapplyAvailableAt(allowReapply ? reapplyPolicy.availableAfter(decided) : null);
        }
        if (app.getAssignedToId() == null) {
            app.setAssignedToId(staff.getId());
            app.setAssignedToName(displayName(staff));
        }
        addInternalNote(app, request.internalNote(), staff);
        applications.save(app);
        if (next == ApplicationStatus.VERIFIED) {
            // Verified means approved: the account becomes a collector account in the same step, so nobody has to
            // remember a second click. If that cannot finish, the application stays Verified and says why.
            try {
                return promote(id, note);
            } catch (CustomException e) {
                track(app, "REVIEW", "Verified, but the account was not switched", e.getMessage(), null, staff, "STAFF", true);
                applications.save(app);
            }
        }
        notifyApplicant(app, next, note, attention);
        return detail(app, staff);
    }

    public StaffDetail reviewDocument(String applicationId, String documentId, DocumentReviewRequest request) {
        User staff = requireReviewer();
        CollectorApplication app = find(applicationId);
        if (!app.getStatus().acceptsDocumentReview()) {
            throw new CustomException("Documents can only be reviewed once the application has been submitted and while it is open.");
        }
        ApplicationDocument doc = findDocument(app, documentId);
        String note = clean(request.note());
        if (request.status() == DocumentReviewStatus.REJECTED && (note == null || note.length() < 5)) {
            throw new CustomException("Please tell the applicant what is wrong with this document so they can replace it.");
        }

        doc.setReviewStatus(request.status());
        doc.setReviewNote(request.status() == DocumentReviewStatus.VERIFIED ? null : note);
        doc.setReviewedById(staff.getId());
        doc.setReviewedByName(displayName(staff));
        doc.setReviewedAt(Instant.now());

        track(app, "REVIEW", (request.status() == DocumentReviewStatus.VERIFIED
                        ? "Document verified: " : "Document needs replacing: ") + doc.getType().label(),
                request.status() == DocumentReviewStatus.VERIFIED ? null : note, null, staff, "STAFF", false);

        boolean started = false;
        if (app.getStatus() == ApplicationStatus.SUBMITTED) {
            moveTo(app, ApplicationStatus.PROCESSING, "Review started", null, staff, "STAFF");
            if (app.getAssignedToId() == null) {
                app.setAssignedToId(staff.getId());
                app.setAssignedToName(displayName(staff));
            }
            started = true;
        }
        applications.save(app);

        if (started) {
            notifyApplicant(app, ApplicationStatus.PROCESSING, null, null);
        } else if (request.status() == DocumentReviewStatus.REJECTED
                && app.getStatus() == ApplicationStatus.MORE_INFO_NEEDED) {
            CompletableFuture.runAsync(() -> emails.sendDocumentRejected(app, doc));
        }
        return detail(app, staff);
    }

    public StaffDetail addNote(String id, String note) {
        User staff = requireReviewer();
        CollectorApplication app = find(id);
        addInternalNote(app, note, staff);
        applications.save(app);
        return detail(app, staff);
    }

    public StaffDetail promote(String id, String note) {
        User staff = requireReviewer();
        CollectorApplication app = find(id);
        if (app.getStatus() != ApplicationStatus.VERIFIED) {
            throw new CustomException("Verify the application first. Move it to Verified once every document has been checked, then try again.");
        }
        User applicant = users.findById(app.getUserId())
                .orElseThrow(() -> new CustomException("The applicant's account could not be found."));
        if (applicant.getRole() == Role.COLLECTOR) {
            throw new CustomException("This account is already a collector account.");
        }
        if (applicant.getRole() != Role.CLIENT) {
            throw new CustomException("Only customer accounts can be made collectors. This account's role is "
                    + applicant.getRole().name() + ".");
        }
        if (!applicant.isActive() || applicant.isArchived()) {
            throw new CustomException("This account is deactivated or archived. Reactivate it before making it a collector.");
        }

        String cleanNote = clean(note);
        applicant.setRole(Role.COLLECTOR);
        users.save(applicant);

        moveTo(app, ApplicationStatus.ACCEPTED, "Approved and made a collector", cleanNote, staff, "STAFF");
        app.setLastPublicNote(cleanNote);
        app.setDecidedAt(Instant.now());
        applications.save(app);
        notifyApplicant(app, ApplicationStatus.ACCEPTED, cleanNote, null);
        return detail(app, staff);
    }

    public StaffDetail reviewIdentity(String applicationId, IdentityReviewRequest request) {
        User staff = requireReviewer();
        CollectorApplication app = find(applicationId);
        if (!app.getStatus().acceptsDocumentReview()) {
            throw new CustomException("Identity can only be reviewed once the application has been submitted and while it is open.");
        }
        ApplicationDocument front = documentOfType(app, DocumentType.ID_FRONT);
        if (front == null) {
            throw new CustomException("The applicant has not uploaded the front of their ID document.");
        }
        String decision = request.status() == null ? "" : request.status().trim().toUpperCase(Locale.ENGLISH);
        String note = clean(request.note());
        boolean confirm;
        if ("CONFIRMED".equals(decision)) {
            confirm = true;
            if (!(request.photoMatches() && request.nameMatches() && request.numberMatches()
                    && request.notExpired() && request.looksGenuine())) {
                throw new CustomException("To confirm identity, tick every point you checked: the photo matches the person, the name and number match, the document is not expired, and it looks genuine.");
            }
        } else if ("REJECTED".equals(decision)) {
            confirm = false;
            if (note == null || note.length() < 10) {
                throw new CustomException("Please tell the applicant what is wrong with the identity document (at least a short sentence). They will see this note.");
            }
        } else {
            throw new CustomException("Please choose CONFIRMED or REJECTED.");
        }

        IdentityReview review = new IdentityReview();
        review.setStatus(decision);
        review.setPhotoMatches(request.photoMatches());
        review.setNameMatches(request.nameMatches());
        review.setNumberMatches(request.numberMatches());
        review.setNotExpired(request.notExpired());
        review.setLooksGenuine(request.looksGenuine());
        review.setNote(confirm ? null : note);
        review.setReviewerId(staff.getId());
        review.setReviewerName(displayName(staff));
        review.setAt(Instant.now());
        app.setIdentityReview(review);

        for (DocumentType type : List.of(DocumentType.ID_FRONT, DocumentType.ID_BACK)) {
            ApplicationDocument doc = documentOfType(app, type);
            if (doc != null) {
                doc.setReviewStatus(confirm ? DocumentReviewStatus.VERIFIED : DocumentReviewStatus.REJECTED);
                doc.setReviewNote(confirm ? null : note);
                doc.setReviewedById(staff.getId());
                doc.setReviewedByName(displayName(staff));
                doc.setReviewedAt(review.getAt());
            }
        }

        track(app, "IDENTITY", confirm ? "Identity confirmed" : "Identity document needs replacing",
                confirm ? null : note, null, staff, "STAFF", false);

        boolean started = false;
        if (app.getStatus() == ApplicationStatus.SUBMITTED) {
            moveTo(app, ApplicationStatus.PROCESSING, "Review started", null, staff, "STAFF");
            if (app.getAssignedToId() == null) {
                app.setAssignedToId(staff.getId());
                app.setAssignedToName(displayName(staff));
            }
            started = true;
        }
        applications.save(app);
        if (started) {
            notifyApplicant(app, ApplicationStatus.PROCESSING, null, null);
        }
        return detail(app, staff);
    }

    public StaffDetail assign(String applicationId, String reviewerId) {
        User actor = requireReviewer();
        if (!ASSIGNER_ROLES.contains(actor.getRole())) {
            throw new CustomException("Only Administrators and Operations can assign an application to someone else. You can take it yourself.");
        }
        CollectorApplication app = find(applicationId);
        if (app.getStatus().isTerminal() || app.getStatus() == ApplicationStatus.DRAFT) {
            throw new CustomException("This application can't be assigned right now.");
        }
        String target = clean(reviewerId);
        if (target == null) {
            if (app.getAssignedToId() != null) {
                app.setAssignedToId(null);
                app.setAssignedToName(null);
                track(app, "ASSIGNMENT", "Unassigned", null, null, actor, "STAFF", true);
            }
        } else {
            User reviewer = users.findById(target)
                    .orElseThrow(() -> new CustomException("That team member could not be found."));
            if (!REVIEWER_ROLES.contains(reviewer.getRole()) || !reviewer.isActive() || reviewer.isArchived()) {
                throw new CustomException("That person can't review applications.");
            }
            if (!reviewer.getId().equals(app.getAssignedToId())) {
                app.setAssignedToId(reviewer.getId());
                app.setAssignedToName(displayName(reviewer));
                track(app, "ASSIGNMENT", "Assigned to " + displayName(reviewer), null, null, actor, "STAFF", true);
            }
        }
        applications.save(app);
        return detail(app, actor);
    }

    public List<ReviewerView> reviewers() {
        requireReviewer();
        Query query = new Query(new Criteria().andOperator(
                Criteria.where("role").in(REVIEWER_ROLES),
                Criteria.where("active").is(true),
                Criteria.where("archived").is(false)));
        return mongo.find(query, User.class).stream()
                .map(u -> new ReviewerView(u.getId(), displayName(u), u.getRole().name(),
                        mongo.count(new Query(new Criteria().andOperator(
                                Criteria.where("assignedToId").is(u.getId()),
                                Criteria.where("status").in(OPEN_STATUSES))), CollectorApplication.class)))
                .sorted(java.util.Comparator.comparing(ReviewerView::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Every application matching the filters as CSV, for a spreadsheet. At most 5000 rows. */
    public String exportCsv(SearchParams p) {
        requireStaff();
        StringBuilder out = new StringBuilder("Reference,Status,Applicant,Email,Phone,Country,Region,City,Vehicle,Documents verified,Documents required,Identity,Assigned to,Days waiting,Submitted\n");
        int page = 0;
        int rows = 0;
        while (rows < 5000) {
            PageResult<StaffSummary> chunk = search(new SearchParams(p.q(), p.statuses(), p.vehicleType(), p.country(),
                    p.region(), p.serviceType(), p.unassigned(), p.assignedTo(), p.submittedFrom(), p.submittedTo(),
                    p.sortBy(), p.direction(), page, 100));
            for (StaffSummary s : chunk.content()) {
                out.append(csv(s.referenceNumber())).append(',').append(csv(s.status().label())).append(',')
                        .append(csv(s.applicantName())).append(',').append(csv(s.applicantEmail())).append(',')
                        .append(csv(s.applicantPhone())).append(',').append(csv(s.country())).append(',')
                        .append(csv(s.region())).append(',').append(csv(s.city())).append(',')
                        .append(csv(s.vehicleType())).append(',').append(s.documentsVerified()).append(',')
                        .append(s.documentsRequired()).append(',').append(csv(s.identityState())).append(',')
                        .append(csv(s.assignedToName())).append(',')
                        .append(s.daysWaiting() == null ? "" : s.daysWaiting()).append(',')
                        .append(s.submittedAt() == null ? "" : s.submittedAt().toString()).append('\n');
                rows++;
            }
            page++;
            if (page >= chunk.totalPages()) {
                break;
            }
        }
        return out.toString();
    }

    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return '"' + v.replace("\"", "\"\"") + '"';
    }

    public DocumentFile openDocumentForStaff(String applicationId, String documentId) {
        User staff = requireStaff();
        CollectorApplication app = find(applicationId);
        ApplicationDocument doc = findDocument(app, documentId);
        log.info("APPLICATION DOCUMENT VIEWED: staff={} application={} document={} type={}",
                staff.getId(), app.getReferenceNumber(), doc.getId(), doc.getType());
        return new DocumentFile(storage.download(doc.getStorageFile()), doc.getFileName(), doc.getMimeType());
    }

    // ============================== INTERNALS ==============================

    private StaffDetail detail(CollectorApplication app, User staff) {
        User account = users.findById(app.getUserId()).orElse(null);
        // A closed application (approved, not approved or withdrawn) has nothing left to decide.
        return mapper.toStaffDetail(app, account,
                REVIEWER_ROLES.contains(staff.getRole()) && !app.getStatus().isTerminal(),
                ASSIGNER_ROLES.contains(staff.getRole()), flags(app, account));
    }

    /** Things a reviewer should look at twice. Each line is plain words, never a verdict. */
    private List<String> flags(CollectorApplication app, User account) {
        List<String> flags = new ArrayList<>();
        if (app.getIdNumberKey() != null && app.getIdType() != null) {
            mongo.find(new Query(new Criteria().andOperator(
                            Criteria.where("idNumberKey").is(app.getIdNumberKey()),
                            Criteria.where("idType").is(app.getIdType()),
                            Criteria.where("userId").ne(app.getUserId()),
                            Criteria.where("status").nin(ApplicationStatus.DRAFT, ApplicationStatus.WITHDRAWN))).limit(3),
                            CollectorApplication.class)
                    .forEach(o -> flags.add("The same ID number is on application " + o.getReferenceNumber() + " ("
                            + o.getApplicantName() + ", " + o.getStatus().label().toLowerCase(Locale.ENGLISH) + ")."));
        }
        if (app.getPayoutAccountNumber() != null) {
            mongo.find(new Query(new Criteria().andOperator(
                            Criteria.where("payoutAccountNumber").is(app.getPayoutAccountNumber()),
                            Criteria.where("userId").ne(app.getUserId()),
                            Criteria.where("status").nin(ApplicationStatus.DRAFT, ApplicationStatus.WITHDRAWN))).limit(3),
                            CollectorApplication.class)
                    .forEach(o -> flags.add("The same payout account is on application " + o.getReferenceNumber() + " ("
                            + o.getApplicantName() + ")."));
        }
        String state = ApplicationMapper.identityState(app);
        IdentityCheck check = app.getIdentityCheck();
        switch (state) {
            case "NOT_CHECKED" -> {
                if (identityChecks.ready()) {
                    flags.add("The automatic identity check was not run.");
                }
            }
            case "CHECK_FAILED" -> flags.add("The automatic identity check did not pass: " + check.getChecks().stream()
                    .filter(c -> !c.isPassed()).map(CheckLine::getTitle).collect(Collectors.joining(", ")) + ".");
            case "NEEDS_NUMBER" -> flags.add("The automatic check could not pick out the document number.");
            case "MANUAL" -> flags.add("The applicant asked for a hand check of the identity document.");
            default -> {
            }
        }
        if (check != null && check.getExpiresAt() != null && check.getExpiresAt().isBefore(LocalDate.now().plusDays(90))) {
            flags.add("The identity document expires on " + check.getExpiresAt() + ".");
        }
        if (app.getDateOfBirth() != null && Period.between(app.getDateOfBirth(), LocalDate.now()).getYears() < 18) {
            flags.add("The applicant is under 18.");
        }
        if (account == null) {
            flags.add("The applicant's account could not be found.");
        } else {
            if (account.getProfilePictureUrl() == null || account.getProfilePictureUrl().isBlank()) {
                flags.add("The account has no profile picture, so there is no face to compare with the ID photo.");
            }
            if (!account.isVerified()) {
                flags.add("The email address on the account is not verified.");
            }
        }
        if (app.getAttemptNumber() > 1) {
            flags.add("The applicant has applied before (attempt " + app.getAttemptNumber() + ").");
        }
        return flags;
    }

    /** How many other people have an active application with this document. The key looks like TYPE:NUMBER. */
    private long holdersOfKey(String userId, String key) {
        int colon = key.indexOf(':');
        if (colon < 0) {
            return 0;
        }
        IdentityDocumentType type;
        try {
            type = IdentityDocumentType.valueOf(key.substring(0, colon));
        } catch (IllegalArgumentException e) {
            return 0;
        }
        Query query = new Query(new Criteria().andOperator(
                Criteria.where("idNumberKey").is(key.substring(colon + 1)),
                Criteria.where("idType").is(type),
                Criteria.where("userId").ne(userId),
                Criteria.where("status").in(ApplicationStatus.SUBMITTED, ApplicationStatus.PROCESSING,
                        ApplicationStatus.MORE_INFO_NEEDED, ApplicationStatus.VERIFIED, ApplicationStatus.ACCEPTED)));
        return mongo.findDistinct(query, "userId", CollectorApplication.class, String.class).size();
    }

    private static String keyOf(String idNumber) {
        if (idNumber == null) {
            return null;
        }
        String key = java.text.Normalizer.normalize(idNumber, java.text.Normalizer.Form.NFD)
                .toUpperCase(Locale.ENGLISH).replaceAll("[^A-Z0-9]", "");
        return key.isEmpty() ? null : key;
    }

    /** Forgets the identity result when the document or the number it was checked against changes. */
    private void resetIdentity(CollectorApplication app, User actor) {
        if (app.getIdentityCheck() == null && app.getIdentityReview() == null) {
            return;
        }
        app.setIdentityCheck(null);
        app.setIdentityReview(null);
        track(app, "IDENTITY", "Identity details changed, the document will be checked again", null, null, actor,
                "APPLICANT", false);
    }

    private ApplicationDocument documentOfType(CollectorApplication app, DocumentType type) {
        return app.getDocuments() == null ? null
                : app.getDocuments().stream().filter(d -> d.getType() == type).findFirst().orElse(null);
    }

    private User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof User user)) {
            throw new CustomException("Please sign in to continue.");
        }
        return user;
    }

    private User requireReviewer() {
        User user = currentUser();
        if (!REVIEWER_ROLES.contains(user.getRole())) {
            throw new CustomException("Only Administrators, Operations and Finance can review and decide applications.");
        }
        return user;
    }

    private User requireStaff() {
        User user = currentUser();
        if (!STAFF_ROLES.contains(user.getRole())) {
            throw new CustomException("You don't have permission to do this.");
        }
        return user;
    }

    private void assertCanApply(User user) {
        if (user.getRole() == Role.COLLECTOR) {
            throw new CustomException("Your account is already a collector account. You do not need to apply again.");
        }
        if (user.getRole() != Role.CLIENT) {
            throw new CustomException("Collector applications are only for customer accounts.");
        }
    }

    private void assertEditable(CollectorApplication app) {
        if (app.getStatus().isEditable()) {
            return;
        }
        if (app.getStatus().isUnderReview()) {
            throw new CustomException("Your application is with our team, so it can't be edited right now. If we need anything, we will email you. You can also withdraw it and start again.");
        }
        throw new CustomException("This application is closed. Start a new application to make changes.");
    }

    private CollectorApplication find(String id) {
        return applications.findById(id).orElseThrow(() -> new CustomException("That application could not be found."));
    }

    private CollectorApplication latestOrThrow(User user) {
        return applications.findFirstByUserIdOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new CustomException("Please save your details first to start your application."));
    }

    private ApplicationDocument findDocument(CollectorApplication app, String documentId) {
        return app.getDocuments().stream().filter(d -> d.getId().equals(documentId)).findFirst()
                .orElseThrow(() -> new CustomException("That document could not be found."));
    }

    private CollectorApplication openOrCreateDraft(User user) {
        Optional<CollectorApplication> latest = applications.findFirstByUserIdOrderByCreatedAtDesc(user.getId());
        if (latest.isPresent() && !latest.get().getStatus().isTerminal()) {
            return latest.get();
        }
        if (latest.isPresent()) {
            ReapplyPolicy.Decision decision = reapplyPolicy.evaluate(latest.get(), Instant.now());
            if (decision.applicable() && !decision.allowed()) {
                throw new CustomException(decision.message());
            }
        }
        return newDraft(user, latest.orElse(null));
    }

    private CollectorApplication newDraft(User user, CollectorApplication previous) {
        CollectorApplication app = new CollectorApplication();
        app.setReferenceNumber(nextReference());
        app.setUserId(user.getId());
        app.setStatus(ApplicationStatus.DRAFT);
        refreshApplicant(app, user);

        if (previous == null) {
            addHistory(app, null, ApplicationStatus.DRAFT, "Application started", null, user, "APPLICANT", "STATUS",
                    null, false);
            return applications.save(app);
        }

        app.setAttemptNumber(previous.getAttemptNumber() + 1);
        app.setPreviousApplicationId(previous.getId());
        app.setPreviousReferenceNumber(previous.getReferenceNumber());
        copyDetails(previous, app);
        app.setLastPublicNote(previous.getLastPublicNote());
        app.setLastCorrections(previous.getLastCorrections() == null
                ? new ArrayList<>() : new ArrayList<>(previous.getLastCorrections()));

        addHistory(app, null, ApplicationStatus.DRAFT, "New application started (attempt " + app.getAttemptNumber() + ")",
                "Based on " + previous.getReferenceNumber(), user, "APPLICANT", "REAPPLY", null, false);

        List<String> carried = carryOverDocuments(previous, app);
        if (previous.getIdentityReview() != null && "CONFIRMED".equals(previous.getIdentityReview().getStatus())
                && documentOfType(app, DocumentType.ID_FRONT) != null) {
            app.setIdentityCheck(previous.getIdentityCheck());
            app.setIdentityReview(previous.getIdentityReview());
        }
        if (!carried.isEmpty()) {
            addHistory(app, null, ApplicationStatus.DRAFT, "Verified documents carried over",
                    "Copied from " + previous.getReferenceNumber() + ". They do not need to be uploaded again.",
                    user, "APPLICANT", "DOCUMENT", carried, false);
        }

        CollectorApplication saved = applications.save(app);
        CompletableFuture.runAsync(() -> emails.sendReapplicationStarted(saved, previous.getReferenceNumber(),
                saved.getLastCorrections(), carried.size()));
        return saved;
    }

    private String ensureStorageFolder(CollectorApplication app) {
        String folder = app.getStorageFolder();
        if (folder == null) {
            folder = storage.applicationFolder(app.getReferenceNumber() + " - " + safeName(app.getApplicantName()));
            app.setStorageFolder(folder);
        }
        return folder;
    }

    private void copyDetails(CollectorApplication from, CollectorApplication to) {
        to.setIdType(from.getIdType());
        to.setIdNumber(from.getIdNumber());
        to.setIdNumberKey(from.getIdNumberKey());
        to.setTaxId(from.getTaxId());
        to.setDateOfBirth(from.getDateOfBirth());
        to.setAlternatePhone(from.getAlternatePhone());
        to.setCountryCode(from.getCountryCode());
        to.setRegion(from.getRegion());
        to.setCity(from.getCity());
        to.setPostalCode(from.getPostalCode());
        to.setPhysicalAddress(from.getPhysicalAddress());
        to.setTimeZone(from.getTimeZone());
        to.setServiceTypes(from.getServiceTypes() == null ? new LinkedHashSet<>() : new LinkedHashSet<>(from.getServiceTypes()));
        to.setVehicleType(from.getVehicleType());
        to.setVehicleRegistration(from.getVehicleRegistration());
        to.setCapacityValue(from.getCapacityValue());
        to.setCapacityUnit(from.getCapacityUnit());
        to.setServiceAreas(from.getServiceAreas() == null ? new ArrayList<>() : new ArrayList<>(from.getServiceAreas()));
        to.setMaxTravelDistanceKm(from.getMaxTravelDistanceKm());
        to.setHelpersCount(from.getHelpersCount());
        to.setAvailableDays(from.getAvailableDays() == null ? new LinkedHashSet<>() : new LinkedHashSet<>(from.getAvailableDays()));
        to.setShiftStart(from.getShiftStart());
        to.setShiftEnd(from.getShiftEnd());
        to.setAvailableForEmergency(from.getAvailableForEmergency());
        to.setYearsOfExperience(from.getYearsOfExperience());
        to.setExperienceSummary(from.getExperienceSummary());
        to.setLanguages(from.getLanguages() == null ? new ArrayList<>() : new ArrayList<>(from.getLanguages()));
        to.setMotivation(from.getMotivation());
        to.setPayoutMethod(from.getPayoutMethod());
        to.setPayoutProvider(from.getPayoutProvider());
        to.setPayoutAccountNumber(from.getPayoutAccountNumber());
        to.setPayoutAccountName(from.getPayoutAccountName());
        to.setEmergencyContact(from.getEmergencyContact());
        to.setReferences(from.getReferences() == null ? new ArrayList<>() : new ArrayList<>(from.getReferences()));
    }

    private List<String> carryOverDocuments(CollectorApplication from, CollectorApplication to) {
        List<String> carried = new ArrayList<>();
        if (from.getDocuments() == null) {
            return carried;
        }
        for (ApplicationDocument old : from.getDocuments()) {
            boolean expired = old.getExpiryDate() != null && old.getExpiryDate().isBefore(LocalDate.now());
            if (old.getReviewStatus() != DocumentReviewStatus.VERIFIED || expired || old.getStorageFile() == null) {
                continue;
            }
            try {
                byte[] bytes = storage.download(old.getStorageFile());
                String extension = "bin";
                int dot = old.getStorageFile().lastIndexOf('.');
                if (dot >= 0 && old.getStorageFile().substring(dot + 1).matches("[A-Za-z0-9]{1,5}")) {
                    extension = old.getStorageFile().substring(dot + 1);
                }
                String name = old.getType().name() + "_" + UUID.randomUUID().toString().substring(0, 8) + "." + extension;
                DiskStorageService.StoredFile stored = storage.upload(ensureStorageFolder(to), name, bytes);

                ApplicationDocument copy = new ApplicationDocument();
                copy.setId(UUID.randomUUID().toString());
                copy.setType(old.getType());
                copy.setStorageFile(stored.path());
                copy.setFileName(old.getFileName());
                copy.setMimeType(old.getMimeType());
                copy.setSizeBytes(old.getSizeBytes());
                copy.setDocumentNumber(old.getDocumentNumber());
                copy.setExpiryDate(old.getExpiryDate());
                copy.setUploadedAt(old.getUploadedAt());
                copy.setReviewStatus(DocumentReviewStatus.VERIFIED);
                copy.setReviewedById(old.getReviewedById());
                copy.setReviewedByName(old.getReviewedByName());
                copy.setReviewedAt(old.getReviewedAt());
                to.getDocuments().add(copy);
                carried.add(old.getType().label());
            } catch (RuntimeException e) {
                log.warn("APPLICATION: could not carry over {} from {} to {}", old.getType(),
                        from.getReferenceNumber(), to.getReferenceNumber());
            }
        }
        return carried;
    }

    private String nextReference() {
        int year = Year.now(ZoneOffset.UTC).getValue();
        Document counter = mongo.findAndModify(
                Query.query(Criteria.where("_id").is("collector-application-" + year)),
                new Update().inc("seq", 1),
                FindAndModifyOptions.options().upsert(true).returnNew(true),
                Document.class, "counters");
        long seq = counter == null ? 1 : ((Number) counter.get("seq")).longValue();
        return String.format(Locale.ENGLISH, "GCA-%d-%06d", year, seq);
    }

    private void refreshApplicant(CollectorApplication app, User user) {
        app.setApplicantName(displayName(user));
        app.setApplicantEmail(user.getEmail());
        app.setApplicantPhone(user.getPhoneNumber());
    }

    private void moveTo(CollectorApplication app, ApplicationStatus to, String title, String note, User actor,
                        String actorType) {
        moveTo(app, to, title, note, actor, actorType, null);
    }

    private void moveTo(CollectorApplication app, ApplicationStatus to, String title, String note, User actor,
                        String actorType, List<String> items) {
        ApplicationStatus from = app.getStatus();
        app.setStatus(to);
        app.setLastStatusChangeAt(Instant.now());
        addHistory(app, from, to, title, note, actor, actorType, "STATUS", items, false);
    }

    private void track(CollectorApplication app, String type, String title, String note, List<String> items,
                       User actor, String actorType, boolean staffOnly) {
        addHistory(app, app.getStatus(), app.getStatus(), title, note, actor, actorType, type, items, staffOnly);
    }

    private void trackDetailsSaved(CollectorApplication app, User user) {
        List<StatusHistoryEntry> history = app.getHistory();
        if (!history.isEmpty()) {
            StatusHistoryEntry last = history.get(history.size() - 1);
            if ("DETAILS".equals(last.getEventType()) && user.getId().equals(last.getActorId())
                    && last.getAt() != null && Duration.between(last.getAt(), Instant.now()).toMinutes() < 30) {
                last.setAt(Instant.now());
                return;
            }
        }
        track(app, "DETAILS", "Details updated", null, null, user, "APPLICANT", false);
    }

    private void addHistory(CollectorApplication app, ApplicationStatus from, ApplicationStatus to, String title,
                            String note, User actor, String actorType, String eventType, List<String> items,
                            boolean staffOnly) {
        StatusHistoryEntry entry = new StatusHistoryEntry();
        entry.setFromStatus(from);
        entry.setToStatus(to);
        entry.setTitle(title);
        entry.setNote(note);
        entry.setActorId(actor.getId());
        entry.setActorName(displayName(actor));
        entry.setActorType(actorType);
        entry.setAt(Instant.now());
        entry.setEventType(eventType);
        entry.setItems(items == null || items.isEmpty() ? null : new ArrayList<>(items));
        entry.setStaffOnly(staffOnly);
        app.getHistory().add(entry);
    }

    private void addInternalNote(CollectorApplication app, String text, User author) {
        String cleaned = clean(text);
        if (cleaned == null) {
            return;
        }
        InternalNote note = new InternalNote();
        note.setId(UUID.randomUUID().toString());
        note.setNote(cleaned);
        note.setAuthorId(author.getId());
        note.setAuthorName(displayName(author));
        note.setAt(Instant.now());
        app.getInternalNotes().add(note);
        track(app, "NOTE", "Internal note added", null, null, author, "STAFF", true);
    }

    private void notifyApplicant(CollectorApplication app, ApplicationStatus status, String note, List<String> items) {
        CompletableFuture.runAsync(() -> emails.sendStatusEmail(app, status, note, items));
    }

    private static String titleFor(ApplicationStatus status) {
        return switch (status) {
            case PROCESSING -> "Review started";
            case MORE_INFO_NEEDED -> "More information requested";
            case VERIFIED -> "Details and documents verified";
            case REJECTED -> "Application not approved";
            default -> status.label();
        };
    }

    private static String displayName(User user) {
        String full = java.util.stream.Stream.of(user.getFirstName(), user.getMiddleName(), user.getLastName())
                .filter(p -> p != null && !p.isBlank()).collect(Collectors.joining(" "));
        return full.isBlank() ? user.getEmail() : full;
    }

    private static String safeName(String name) {
        if (name == null) {
            return "Applicant";
        }
        String cleaned = name.replaceAll("[^A-Za-z0-9 ]", "").replaceAll("\\s+", " ").trim();
        if (cleaned.length() > 60) {
            cleaned = cleaned.substring(0, 60).trim();
        }
        return cleaned.isEmpty() ? "Applicant" : cleaned;
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String phone(String raw, String label, String countryCode) {
        String cleaned = clean(raw);
        if (cleaned == null) {
            return null;
        }
        String normalized = PhoneNumbers.normalize(cleaned, countryCode);
        if (normalized == null) {
            throw new CustomException("Please enter a valid phone number for your " + label
                    + ". Start with your country code, for example +12025550123"
                    + (countryCode == null ? ", or choose your country first." : "."));
        }
        return normalized;
    }

    private List<String> cleanList(List<String> values) {
        return values.stream().map(CollectorApplicationService::clean).filter(java.util.Objects::nonNull)
                .distinct().collect(Collectors.toCollection(ArrayList::new));
    }

    private void applyDetails(CollectorApplication app, ApplicationDetails in) {
        if (in.countryCode() != null) {
            String raw = clean(in.countryCode());
            if (raw == null) {
                app.setCountryCode(null);
            } else {
                String code = Countries.normalize(raw);
                if (code == null) {
                    throw new CustomException("We could not recognise that country. Please choose one from the list.");
                }
                app.setCountryCode(code);
            }
        }
        if (in.idType() != null) {
            app.setIdType(in.idType());
        }
        if (in.idNumber() != null) {
            String id = clean(in.idNumber());
            app.setIdNumber(id == null ? null : id.toUpperCase(Locale.ENGLISH).replaceAll("\\s+", " "));
            app.setIdNumberKey(keyOf(app.getIdNumber()));
            if (app.getIdNumber() != null && idUsedElsewhere(app)) {
                app.setIdNumber(null);
                app.setIdNumberKey(null);
                throw new CustomException("This ID number is already used in another application. If you think this is a mistake, please contact support.");
            }
        }
        if (in.taxId() != null) {
            String tax = clean(in.taxId());
            app.setTaxId(tax == null ? null : tax.toUpperCase(Locale.ENGLISH));
        }
        if (in.dateOfBirth() != null) {
            int age = Period.between(in.dateOfBirth(), LocalDate.now()).getYears();
            if (age < 18) {
                throw new CustomException("You must be at least 18 years old to apply.");
            }
            if (age > 80) {
                throw new CustomException("Please check your date of birth. It looks too far in the past.");
            }
            app.setDateOfBirth(in.dateOfBirth());
        }
        if (in.alternatePhone() != null) {
            app.setAlternatePhone(phone(in.alternatePhone(), "alternate phone number", app.getCountryCode()));
        }

        if (in.region() != null) {
            app.setRegion(clean(in.region()));
        }
        if (in.city() != null) {
            app.setCity(clean(in.city()));
        }
        if (in.postalCode() != null) {
            app.setPostalCode(clean(in.postalCode()));
        }
        if (in.physicalAddress() != null) {
            app.setPhysicalAddress(clean(in.physicalAddress()));
        }
        if (in.timeZone() != null) {
            String zone = clean(in.timeZone());
            if (zone != null && !java.time.ZoneId.getAvailableZoneIds().contains(zone)) {
                throw new CustomException("We could not recognise that time zone. Please choose one from the list, for example Africa/Nairobi.");
            }
            app.setTimeZone(zone);
        }

        if (in.serviceTypes() != null) {
            app.setServiceTypes(new LinkedHashSet<>(in.serviceTypes()));
        }
        if (in.vehicleType() != null) {
            app.setVehicleType(in.vehicleType());
            if (!in.vehicleType().motorized()) {
                app.setVehicleRegistration(null);
            }
        }
        if (in.vehicleRegistration() != null) {
            String reg = clean(in.vehicleRegistration());
            app.setVehicleRegistration(reg == null ? null : reg.toUpperCase(Locale.ENGLISH).replaceAll("\\s+", " "));
        }
        if (in.capacityValue() != null) {
            app.setCapacityValue(in.capacityValue());
        }
        if (in.capacityUnit() != null) {
            app.setCapacityUnit(in.capacityUnit());
        }
        if (in.serviceAreas() != null) {
            app.setServiceAreas(cleanList(in.serviceAreas()));
        }
        if (in.maxTravelDistanceKm() != null) {
            app.setMaxTravelDistanceKm(in.maxTravelDistanceKm());
        }
        if (in.helpersCount() != null) {
            app.setHelpersCount(in.helpersCount());
        }

        if (in.availableDays() != null) {
            app.setAvailableDays(new LinkedHashSet<>(in.availableDays()));
        }
        if (in.shiftStart() != null) {
            app.setShiftStart(clean(in.shiftStart()));
        }
        if (in.shiftEnd() != null) {
            app.setShiftEnd(clean(in.shiftEnd()));
        }
        if (in.availableForEmergency() != null) {
            app.setAvailableForEmergency(in.availableForEmergency());
        }

        if (in.yearsOfExperience() != null) {
            app.setYearsOfExperience(in.yearsOfExperience());
        }
        if (in.experienceSummary() != null) {
            app.setExperienceSummary(clean(in.experienceSummary()));
        }
        if (in.languages() != null) {
            app.setLanguages(cleanList(in.languages()));
        }
        if (in.motivation() != null) {
            app.setMotivation(clean(in.motivation()));
        }
        if (in.payoutMethod() != null) {
            app.setPayoutMethod(in.payoutMethod());
        }
        if (in.payoutProvider() != null) {
            app.setPayoutProvider(clean(in.payoutProvider()));
        }
        if (in.payoutAccountNumber() != null) {
            String account = clean(in.payoutAccountNumber());
            if (account != null && app.getPayoutMethod() == PayoutMethod.MOBILE_MONEY) {
                account = phone(account, "mobile money number", app.getCountryCode());
            }
            app.setPayoutAccountNumber(account);
        }
        if (in.payoutAccountName() != null) {
            app.setPayoutAccountName(clean(in.payoutAccountName()));
        }

        EmergencyContactInput ec = in.emergencyContact();
        if (ec != null) {
            CollectorApplication.EmergencyContact contact = app.getEmergencyContact() == null
                    ? new CollectorApplication.EmergencyContact() : app.getEmergencyContact();
            if (ec.name() != null) {
                contact.setName(clean(ec.name()));
            }
            if (ec.relationship() != null) {
                contact.setRelationship(clean(ec.relationship()));
            }
            if (ec.phone() != null) {
                contact.setPhone(phone(ec.phone(), "emergency contact", app.getCountryCode()));
            }
            app.setEmergencyContact(contact);
        }
        if (in.references() != null) {
            List<CollectorApplication.Reference> refs = new ArrayList<>();
            for (ReferenceInput r : in.references()) {
                if (r == null || clean(r.name()) == null) {
                    continue;
                }
                CollectorApplication.Reference ref = new CollectorApplication.Reference();
                ref.setName(clean(r.name()));
                ref.setRelationship(clean(r.relationship()));
                ref.setPhone(phone(r.phone(), "reference", app.getCountryCode()));
                refs.add(ref);
            }
            app.setReferences(refs);
        }

        if (in.acceptedTerms() != null) {
            app.setAcceptedTerms(in.acceptedTerms());
        }
        if (in.consentToBackgroundCheck() != null) {
            app.setConsentToBackgroundCheck(in.consentToBackgroundCheck());
        }
        if (in.confirmsInfoIsTrue() != null) {
            app.setConfirmsInfoIsTrue(in.confirmsInfoIsTrue());
        }
    }

    private boolean idUsedElsewhere(CollectorApplication app) {
        if (app.getIdNumber() == null) {
            return false;
        }
        Criteria c = new Criteria().andOperator(
                Criteria.where("idNumber").is(app.getIdNumber()),
                Criteria.where("idType").is(app.getIdType()),
                Criteria.where("countryCode").is(app.getCountryCode()),
                Criteria.where("userId").ne(app.getUserId()),
                Criteria.where("status").in(ApplicationStatus.SUBMITTED, ApplicationStatus.PROCESSING,
                        ApplicationStatus.MORE_INFO_NEEDED, ApplicationStatus.VERIFIED, ApplicationStatus.ACCEPTED));
        return mongo.exists(new Query(c), CollectorApplication.class);
    }
}