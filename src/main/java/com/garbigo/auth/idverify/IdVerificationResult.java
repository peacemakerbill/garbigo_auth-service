package com.garbigo.auth.idverify;

import com.garbigo.auth.enums.IdentityDocumentType;

import java.time.LocalDate;
import java.util.List;

/**
 * The answer to one automatic check. {@code status} is VERIFIED (every check passed), REJECTED (the failed checks say
 * why and what to do) or NEEDS_NUMBER (everything else passed but the document number could not be picked out with
 * certainty, so the person types it and checks again).
 */
public record IdVerificationResult(boolean verified, String status, String message, List<Check> checks,
                                   IdentityDocumentType idType, String idNumberMasked, String numberKey, LocalDate expiresAt,
                                   int attemptsLeftToday) {

    /** One thing that was looked at. {@code passed} false is a reason for rejection; {@code detail} says what to do. */
    public record Check(String code, String title, boolean passed, String detail) {
    }
}
