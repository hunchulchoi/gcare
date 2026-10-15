package kr.gcare.service;

public class ReviewDecisionInput {
    public String categoryCode;
    public String categoryPublicationId;
    public String credentialId;
    public String expectedPreviousDecisionId;
    public String result;
    public String reason;
    public String policyVersion;
    public String validFrom;
    public String validTo;
    /** Optional memo recorded in the same transaction as the decision (ICARE-58). */
    public WorkNoteDraft note;
}
