package kr.gcare.service;

import java.util.List;

/** Bodies of the administrator claim processing calls (ICARE-40): reason for a rejection, optional linked memo, ids for bulk approval. */
public class AdminVoucherClaimDecision {
    public String reason;
    public WorkNoteDraft note;
    public List<String> claimIds;
}
