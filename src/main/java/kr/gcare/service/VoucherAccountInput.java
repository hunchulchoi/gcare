package kr.gcare.service;

public class VoucherAccountInput {
    public String bankCode;
    public String accountNumber;
    public String holderName;
    /** -1 when the member has no account yet, otherwise the revision last read. */
    public Long expectedRevision;
}
