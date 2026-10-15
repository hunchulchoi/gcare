package kr.gcare.service;

import java.util.List;

/** Body of a voucher claim submission: the usages to claim and an optional work-note memo. */
public class VoucherClaimInput {
    public List<String> matchRequestIds;
    public WorkNoteDraft note;
}
