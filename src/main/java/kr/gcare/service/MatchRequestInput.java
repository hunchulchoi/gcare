package kr.gcare.service;

public class MatchRequestInput {
    public String demandSnapshotId;
    public String caregiverId;
    /** Optional work-note memo recorded with the request. */
    public WorkNoteDraft note;
}
