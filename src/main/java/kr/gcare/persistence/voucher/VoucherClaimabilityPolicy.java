package kr.gcare.persistence.voucher;

/**
 * Policy point: which usages of a claimant may be claimed (ICARE-39). The policy is a JPQL condition so that the claimable list, the
 * submission re-check and the review's {@code voucherClaimEligible} flag are decided in one place. Interim decisions: docs/policy-consultation.md section 2.
 */
public interface VoucherClaimabilityPolicy {
    /**
     * JPQL boolean expression (starting with {@code and}) over {@code MatchRequest r} and the claimant's {@code SatisfactionReview s}.
     * Bound parameters: {@code :member}, {@code :now} (epoch millis) and {@code :yes} (Boolean.TRUE). It must not reference claims;
     * "not yet claimed" is enforced separately by the usage lock.
     */
    String condition();
}
