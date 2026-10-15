package kr.gcare.service;

import org.springframework.stereotype.Component;

/**
 * Interim default: SUBMITTED -> CANCELLED by the claimant; SUBMITTED -> APPROVED or REJECTED and APPROVED -> PAID by an administrator
 * (the administrator endpoints belong to ICARE-40/41). Only a cancelled claim frees its usages; a rejected claim keeps them locked.
 */
@Component
public class DefaultVoucherClaimStatusPolicy implements VoucherClaimStatusPolicy {
    @Override public boolean allows(String from,String to,String actorRole) {
        if("SUBMITTED".equals(from)&&"CANCELLED".equals(to))return "USER".equals(actorRole);
        if("SUBMITTED".equals(from)&&("APPROVED".equals(to)||"REJECTED".equals(to)))return "ADMIN".equals(actorRole);
        return "APPROVED".equals(from)&&"PAID".equals(to)&&"ADMIN".equals(actorRole);
    }
    @Override public boolean releasesUsages(String state){return "CANCELLED".equals(state);}
}
