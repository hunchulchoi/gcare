package kr.gcare.service;

import java.time.Instant;

/** When an approved match request must be confirmed by both sides (ICARE-26). Policy point; the rule is a development assumption (docs/policy-consultation.md section 5). */
public interface ConfirmationDeadlinePolicy {
    /** The last moment at which the request approved at {@code approvedAt} may still be confirmed; later it is cancelled automatically. */
    Instant deadline(Instant approvedAt);
}
