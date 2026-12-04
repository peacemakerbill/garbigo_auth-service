package com.garbigo.auth.idverify;

import com.garbigo.auth.enums.IdentityDocumentType;
import com.garbigo.auth.exception.CustomException;
import com.garbigo.auth.idverify.IdVerificationResult.Check;
import com.garbigo.auth.model.IdVerificationAttempt;
import com.garbigo.auth.repository.IdVerificationAttemptRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.ToLongFunction;

/**
 * Checks photos of an identity document (national ID, passport, driving licence, residence permit) on the spot. The
 * caller keeps the document and decides what the outcome means: this class only looks at the pictures and answers.
 *
 * What is checked, in this order, and why:
 *  1. The picture is a real, readable picture of a usable size, sharp, and neither too dark nor washed out. A
 *     document you cannot read is not a document you can verify.
 *  2. It carries no trace of an editing program in its metadata.
 *  3. The text is read. The kind of document must fit the one chosen, the person's first and last name must be on it,
 *     and a document number must be found: from the machine readable lines when there are any (their check digits must
 *     add up), otherwise next to a number label, otherwise typed by the person and found on the page.
 *  4. The expiry date, when there is one, is in the future.
 *  5. The number is not already used by more people than one document may belong to.
 *
 * The pictures are analysed in memory and thrown away. Only the outcome of each try is kept, never the picture and never
 * the number, so the attempt log carries no personal data.
 *
 * Honest limits: this proves the picture is clear, unaltered as far as these checks can see, and consistent with what the
 * applicant typed. It cannot prove the document is genuine against a national register, and a skilled forger can defeat
 * any single heuristic. That is why a staff member still looks at the document and confirms the identity by hand.
 */
@Slf4j
@Service
public class IdentityCheckService {

    private final IdVerificationProperties props;
    private final OcrEngine ocr;
    private final IdCheckStatus status;
    private final IdVerificationAttemptRepository attempts;
    private final Semaphore slots;

    public IdentityCheckService(IdVerificationProperties props, OcrEngine ocr, IdCheckStatus status,
                                IdVerificationAttemptRepository attempts) {
        this.props = props;
        this.ocr = ocr;
        this.status = status;
        this.attempts = attempts;
        this.slots = new Semaphore(Math.max(1, props.getMaxParallelChecks()), true);
    }

    /** True when checks are switched on and the text reader is installed. Staff review works either way. */
    public boolean ready() {
        return status.ready();
    }

    /**
     * @param userId           whose attempts are counted
     * @param typedNumber      the number the applicant typed, or blank
     * @param usersOfNumberKey how many other people already hold this document, given "TYPE:NUMBER"
     */
    public IdVerificationResult check(String userId, String firstName, String lastName, IdentityDocumentType type,
                                      byte[] front, byte[] back, String typedNumber, ToLongFunction<String> usersOfNumberKey) {
        if (!props.isEnabled()) {
            throw new CustomException("Automatic document checks are switched off on this server. A team member will check your document by hand.");
        }
        if (blank(firstName) || blank(lastName)) {
            throw new CustomException("Add your first and last name to your profile first. They are matched against the document.");
        }
        if (front == null || front.length == 0) {
            throw new CustomException("Add a photo of the front of the document first.");
        }
        int used = (int) attempts.countByUserIdAndAtAfter(userId, Instant.now().minus(24, ChronoUnit.HOURS));
        if (used >= props.getMaxAttemptsPerDay()) {
            throw new CustomException("You have tried too many times today. Please try again tomorrow, or wait for a team member to check your document.");
        }
        if (!ocr.available()) {
            throw new CustomException("Automatic document checks are not available right now. A team member will check your document by hand.");
        }

        List<Check> checks = new ArrayList<>();
        List<BufferedImage> images = new ArrayList<>();
        List<byte[]> raw = new ArrayList<>();
        List<Boolean> cut = new ArrayList<>();
        load(front, "front", checks, images, raw, cut);
        if (back != null && back.length > 0) {
            load(back, "back", checks, images, raw, cut);
        }

        // Pictures first. Stop here when they are not good enough: reading them would waste time.
        if (checks.stream().allMatch(Check::passed)) {
            for (int i = 0; i < images.size(); i++) {
                pictureChecks(images.get(i), raw.get(i), cut.get(i),
                        images.size() > 1 ? (i == 0 ? "front" : "back") : null, checks);
            }
        }
        if (checks.stream().anyMatch(c -> !c.passed())) {
            return finish(userId, type, checks, null, null, "REJECTED", used);
        }

        List<String> lines = readAll(images);
        LocalDate today = LocalDate.now();
        IdTextParser.Parsed parsed = IdTextParser.parse(lines, today);

        checks.add(parsed.readableWords() >= props.getMinReadableWords()
                ? pass("READABLE", "Text can be read")
                : fail("UNREADABLE", "Text can be read",
                        "We could not read enough printed text. Lay the document flat, fill the frame, avoid reflections and try again."));

        boolean wrongKind = IdTextParser.contradicts(parsed.hintedTypes(), type);
        checks.add(wrongKind
                ? fail("WRONG_DOCUMENT_TYPE", "Document type", "The words on this picture do not look like a "
                        + type.label().toLowerCase() + ". Choose the right type, or add the right document.")
                : pass("DOCUMENT_TYPE", "Document type"));

        Optional<Mrz.Data> zone = parsed.mrz().data();
        if (parsed.mrz().found() && zone.isEmpty()) {
            checks.add(fail("MRZ_INVALID", "Machine readable lines",
                    "The two or three lines of letters and < signs at the bottom did not pass their check digits. "
                            + "Take the picture again, closer and sharper, so they can be read exactly."));
        } else if (zone.isPresent()) {
            checks.add(pass("MRZ_VALID", "Machine readable lines"));
        }

        boolean nameOk = IdTextParser.containsName(lines, firstName, lastName)
                || zone.map(z -> IdTextParser.sameName(z.surname(), z.givenNames(), firstName, lastName)).orElse(false);
        checks.add(nameOk
                ? pass("NAME_MATCH", "Name matches your profile")
                : fail("NAME_MISMATCH", "Name matches your profile",
                        "We could not find \"" + firstName.trim() + " " + lastName.trim() + "\" on the document. Your first and "
                                + "last name on your profile must be the same as on the document. Correct the profile, or check the picture is clear."));

        String number = null;
        boolean needsNumber = false;
        String typed = typedNumber == null ? "" : typedNumber.trim();
        List<String> candidates = new ArrayList<>(parsed.labelledNumbers());
        zone.ifPresent(z -> candidates.add(0, z.documentNumber()));
        if (!typed.isEmpty()) {
            Set<String> pool = new LinkedHashSet<>(candidates);
            pool.addAll(parsed.otherNumbers());
            boolean found = pool.stream().anyMatch(c -> IdTextParser.sameNumber(c, typed));
            if (found) {
                number = IdTextParser.normalize(typed);
                checks.add(pass("NUMBER", "Document number"));
            } else {
                checks.add(fail("NUMBER_NOT_ON_DOCUMENT", "Document number",
                        "The number you typed does not appear on the document. Check it, or take a clearer picture of the part that shows it."));
            }
        } else if (zone.isPresent()) {
            number = IdTextParser.normalize(zone.get().documentNumber());
            checks.add(pass("NUMBER", "Document number"));
        } else {
            Set<String> distinct = new LinkedHashSet<>();
            for (String c : parsed.labelledNumbers()) {
                String n = IdTextParser.normalize(c);
                if (distinct.stream().noneMatch(d -> IdTextParser.sameNumber(d, n))) {
                    distinct.add(n);
                }
            }
            if (distinct.size() == 1) {
                number = distinct.iterator().next();
                checks.add(pass("NUMBER", "Document number"));
            } else {
                needsNumber = true;
                checks.add(fail("NUMBER_UNCERTAIN", "Document number",
                        distinct.isEmpty()
                                ? "We could not pick out the document number with certainty. Type it in the ID number box and check again. It must appear on the document."
                                : "We found more than one possible number. Type the right one in the ID number box and check again."));
            }
        }

        LocalDate expiry = zone.map(Mrz.Data::expiry).orElse(null);
        List<LocalDate> expiryDates = expiry != null ? List.of(expiry) : parsed.expiryDates();
        if (IdTextParser.expired(expiryDates, today)) {
            checks.add(fail("EXPIRED", "Not expired", "This document has expired. Use a valid one."));
        } else {
            checks.add(pass("NOT_EXPIRED", "Not expired"));
            if (expiry == null && !expiryDates.isEmpty()) {
                expiry = expiryDates.stream().max(LocalDate::compareTo).orElse(null);
            }
        }

        boolean othersFailed = checks.stream().anyMatch(c -> !c.passed() && !c.code().equals("NUMBER_UNCERTAIN"));
        if (number != null && !othersFailed) {
            String key = type.name() + ":" + number;
            long others = usersOfNumberKey == null ? 0 : usersOfNumberKey.applyAsLong(key);
            int limit = Math.max(1, props.getMaxAccountsPerDocument());
            if (others >= limit) {
                checks.add(fail("NUMBER_IN_USE", "Document not used by another person",
                        "This document is already linked to another account. If that account is yours, sign in to it. Otherwise contact support."));
                return finish(userId, type, checks, null, null, "REJECTED", used);
            }
            checks.add(pass("NUMBER_UNIQUE", "Document not used by another person"));
            IdVerificationResult done = finish(userId, type, checks, number, expiry, "VERIFIED", used);
            return new IdVerificationResult(done.verified(), done.status(), done.message(), done.checks(), done.idType(),
                    done.idNumberMasked(), key, done.expiresAt(), done.attemptsLeftToday());
        }
        if (needsNumber && !othersFailed) {
            return finish(userId, type, checks, null, null, "NEEDS_NUMBER", used);
        }
        return finish(userId, type, checks, null, null, "REJECTED", used);
    }

    private IdVerificationResult finish(String userId, IdentityDocumentType type, List<Check> checks, String number,
                                        LocalDate expiry, String outcome, int used) {
        List<String> failed = checks.stream().filter(c -> !c.passed()).map(Check::code).toList();
        IdVerificationAttempt attempt = new IdVerificationAttempt();
        attempt.setUserId(userId);
        attempt.setIdType(type);
        attempt.setOutcome(outcome);
        attempt.setFailedChecks(failed);
        attempt.setAt(Instant.now());
        try {
            attempts.save(attempt);
        } catch (RuntimeException e) {
            log.warn("Could not record an identity check attempt: {}", e.getMessage());
        }
        int left = Math.max(0, props.getMaxAttemptsPerDay() - used - 1);
        String message = switch (outcome) {
            case "VERIFIED" -> "The automatic checks passed. A team member will still confirm your document.";
            case "NEEDS_NUMBER" -> checks.stream().filter(c -> !c.passed()).map(Check::detail).findFirst()
                    .orElse("Type the document number and check again.");
            default -> checks.stream().filter(c -> !c.passed()).map(Check::detail).findFirst()
                    .orElse("The document could not be checked.");
        };
        return new IdVerificationResult("VERIFIED".equals(outcome), outcome, message, checks, type,
                number == null ? null : IdTextParser.mask(number), null, expiry, left);
    }

    /**
     * Decodes one picture. The document is then cut out of it, stood upright and straightened (when it can be found), so
     * the checks and the reader see the document and not the table around it.
     */
    private void load(byte[] data, String side, List<Check> checks, List<BufferedImage> images, List<byte[]> raw,
                      List<Boolean> cut) {
        String title = "Picture of the " + side;
        long max = props.getMaxFileSizeMb() * 1024L * 1024L;
        if (data.length > max) {
            checks.add(fail("TOO_LARGE", title, "Each picture must be " + props.getMaxFileSizeMb() + " MB or smaller."));
            return;
        }
        try {
            BufferedImage decoded = ImageAnalysis.decode(data, props.getMaxPixels());
            DocumentNormalizer.Result found = props.isAutoCrop()
                    ? DocumentNormalizer.normalize(decoded) : new DocumentNormalizer.Result(decoded, false);
            images.add(found.image());
            cut.add(found.cardFound());
            raw.add(data);
            checks.add(pass("FILE_" + side.toUpperCase(), title));
        } catch (IllegalArgumentException e) {
            checks.add(fail("UNREADABLE_FILE", title, e.getMessage() + " Use a JPEG or PNG picture."));
        }
    }

    private void pictureChecks(BufferedImage image, byte[] data, boolean cut, String side, List<Check> checks) {
        String where = side == null ? "" : " (" + side + ")";
        ImageAnalysis.Metrics m = ImageAnalysis.measure(image);

        boolean bigEnough = cut ? Math.max(m.width(), m.height()) >= props.getMinCardLongSide()
                : m.shortSide() >= props.getMinShortSide();
        checks.add(bigEnough
                ? pass("RESOLUTION", "Picture size" + where)
                : fail("TOO_SMALL", "Picture size" + where, cut
                        ? "The document is too small in the picture (only " + Math.max(m.width(), m.height())
                                + " pixels across). Move closer so it fills most of the frame, or use the camera at full quality."
                        : "The picture is too small to read (" + m.width() + " by " + m.height()
                                + "). Move closer, or use the camera at full quality."));

        checks.add(m.sharpness() >= props.getMinSharpness()
                ? pass("SHARP", "Sharpness" + where)
                : fail("BLURRY", "Sharpness" + where, "The picture is blurred. Hold the phone steady, let it focus, and take it again."));

        boolean exposureOk = m.brightness() >= props.getMinBrightness() && m.brightness() <= props.getMaxBrightness()
                && m.contrast() >= props.getMinContrast();
        String exposureHint = m.brightness() < props.getMinBrightness() ? "It is too dark. Take it in good light."
                : m.brightness() > props.getMaxBrightness() ? "It is too bright or washed out. Avoid direct light and reflections."
                : "It looks flat and washed out. Take it in even daylight, on a plain dark surface.";
        checks.add(exposureOk ? pass("LIGHT", "Lighting" + where) : fail("BAD_LIGHT", "Lighting" + where, exposureHint));

        List<String> traces = TamperAnalysis.editorTraces(data);
        checks.add(traces.isEmpty()
                ? pass("NOT_EDITED", "Not edited" + where)
                : fail("EDITED", "Not edited" + where, "This picture has been saved by an editing program (" + traces.get(0)
                        + "). Take a new photo of the document with your camera and send that."));
    }

    /** Reads every picture. A slot limits how many readings run at once, because reading is heavy. */
    private List<String> readAll(List<BufferedImage> images) {
        boolean got;
        try {
            got = slots.tryAcquire(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CustomException("Document checks are busy. Please try again in a moment.");
        }
        if (!got) {
            throw new CustomException("Document checks are busy. Please try again in a moment.");
        }
        try {
            List<String> lines = new ArrayList<>();
            for (BufferedImage image : images) {
                lines.addAll(ocr.read(DocumentNormalizer.enhance(image)));
            }
            return lines;
        } catch (IOException e) {
            log.warn("Reading an identity document failed: {}", e.getMessage());
            throw new CustomException("Automatic document checks are not available right now. A team member will check your document by hand.");
        } finally {
            slots.release();
        }
    }

    private static Check pass(String code, String title) {
        return new Check(code, title, true, null);
    }

    private static Check fail(String code, String title, String detail) {
        return new Check(code, title, false, detail);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
