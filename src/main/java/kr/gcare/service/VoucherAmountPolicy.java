package kr.gcare.service;

import java.util.Date;
import kr.gcare.persistence.match.MatchRequest;
import kr.gcare.persistence.voucher.VoucherAmountRule;

/** Policy point: the amount of one claimed usage (ICARE-39). Interim decisions: docs/policy-consultation.md section 2. */
public interface VoucherAmountPolicy {
    /** The rule that applies to a claimant of the category at the submission time, or null when none exists. */
    VoucherAmountRule ruleFor(String categoryCode,Date submittedAt);
    /** Amount of one usage under the rule. */
    long lineAmount(VoucherAmountRule rule,MatchRequest usage);
}
