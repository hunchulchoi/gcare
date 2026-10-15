package kr.gcare.service;

public class VoucherEligibleUserInput {
    public String memberId;
    public String categoryCode;
    /** Optional ISO dates (yyyy-MM-dd); inclusive. */
    public String validFrom;
    public String validTo;
    /** Required by PUT only. */
    public Long expectedRevision;
}
