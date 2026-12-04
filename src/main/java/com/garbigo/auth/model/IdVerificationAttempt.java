package com.garbigo.auth.model;

import com.garbigo.auth.enums.IdentityDocumentType;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * One try at checking an identity document. It records the outcome and which checks failed, never the picture and never
 * the document number. It limits how often one account may try, and it is kept as an audit trail.
 */
@Data
@Document(collection = "id_verification_attempts")
public class IdVerificationAttempt {

    @Id
    private String id;

    @Indexed
    private String userId;

    private IdentityDocumentType idType;

    /** VERIFIED, REJECTED or NEEDS_NUMBER. */
    private String outcome;

    /** Codes of the checks that did not pass, for example BLURRY or NAME_MISMATCH. */
    private List<String> failedChecks;

    @Indexed
    private Instant at;
}
