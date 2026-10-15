package kr.gcare.service;

import static org.junit.Assert.*;

import org.junit.Test;

/** ICARE-39 interim state policy: docs/policy-consultation.md section 2. */
public class VoucherClaimStatusPolicyTest {
    private final VoucherClaimStatusPolicy policy=new DefaultVoucherClaimStatusPolicy();

    @Test public void claimantMayOnlyCancelASubmittedClaim() {
        assertTrue(policy.allows("SUBMITTED","CANCELLED","USER"));
        assertFalse(policy.allows("SUBMITTED","CANCELLED","ADMIN"));
        for(String from:new String[]{"APPROVED","REJECTED","PAID","CANCELLED"})assertFalse(from,policy.allows(from,"CANCELLED","USER"));
        for(String to:new String[]{"APPROVED","REJECTED","PAID"})assertFalse(to,policy.allows("SUBMITTED",to,"USER"));
    }
    @Test public void administratorDecidesAndPays() {
        assertTrue(policy.allows("SUBMITTED","APPROVED","ADMIN"));
        assertTrue(policy.allows("SUBMITTED","REJECTED","ADMIN"));
        assertTrue(policy.allows("APPROVED","PAID","ADMIN"));
        assertFalse(policy.allows("SUBMITTED","PAID","ADMIN"));
        assertFalse(policy.allows("REJECTED","APPROVED","ADMIN"));
        assertFalse(policy.allows("PAID","APPROVED","ADMIN"));
        assertFalse(policy.allows("APPROVED","PAID","USER"));
    }
    @Test public void onlyCancellationFreesUsages() {
        assertTrue(policy.releasesUsages("CANCELLED"));
        for(String state:new String[]{"SUBMITTED","APPROVED","REJECTED","PAID"})assertFalse(state,policy.releasesUsages(state));
    }
}
