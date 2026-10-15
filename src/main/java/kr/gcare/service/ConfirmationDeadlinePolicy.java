package kr.gcare.service;

import java.time.Instant;

/** When an approved match request must be confirmed by both sides (ICARE-26). Policy point; the rule is a development assumption (docs/policy-consultation.md section 5). */
public interface ConfirmationDeadlinePolicy {
    /** The last moment at which the request approved at {@code approvedAt} may still be confirmed; later it is cancelled automatically. */
    Instant deadline(Instant approvedAt);

    /**
     * The deadline never exceeds the care start: when the business-day deadline is later than {@code careStartAt} it is {@code careStartAt};
     * when the care already started at approval it is the approval time itself, so the next automatic cancellation run picks it up
     * (docs/policy-consultation.md section 5).
     */
    default Instant deadline(Instant approvedAt, Instant careStartAt) {
        Instant limit = careStartAt.isBefore(approvedAt) ? approvedAt : careStartAt;
        Instant byBusinessDays = deadline(approvedAt);
        return byBusinessDays.isAfter(limit) ? limit : byBusinessDays;
    }
}
