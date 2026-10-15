package kr.gcare.persistence.voucher;

import org.springframework.stereotype.Component;

/**
 * Interim default: the match is confirmed by both sides, the care has ended, the claimant's own review is completed and USED, and the caregiver
 * has not reported the match as INACTIVE. An activity report is not required.
 */
@Component
public class DefaultVoucherClaimabilityPolicy implements VoucherClaimabilityPolicy {
    @Override public String condition() {
        return " and r.status='CONFIRMED' and r.userConfirmed=:yes and r.caregiverConfirmed=:yes and r.careEndAt<=:now and s.completed=:yes and s.usageFlag='USED'"
            +" and not exists (select a.matchRequestId from ActivityReport a where a.matchRequestId=r.matchRequestId and a.activityFlag='INACTIVE')";
    }
}
