package kr.gcare.service;

public class SatisfactionReviewInput {
    public String usageFlag;
    public String unusedReasonCode;
    public Integer score;
    public String reviewText;
    /** Required by edits only; the revision the client last read. */
    public Long expectedRevision;
}
