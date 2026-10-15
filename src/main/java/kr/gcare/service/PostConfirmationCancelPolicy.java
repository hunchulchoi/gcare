package kr.gcare.service;

/**
 * Who may cancel a CONFIRMED match and when (ICARE-27). Policy point; the rules are development assumptions (docs/policy-consultation.md section 6).
 * Each method returns {@code null} when the cancellation is allowed, otherwise the error code of the refusal.
 */
public interface PostConfirmationCancelPolicy {
    /** The user or the caregiver cancels {@code nowMillis} for a care period starting at {@code careStartAt}. */
    String partyDenial(long careStartAt,long nowMillis,boolean voucherClaimed);
    /** An administrator cancels the match. */
    String adminDenial(boolean voucherClaimed);
}
