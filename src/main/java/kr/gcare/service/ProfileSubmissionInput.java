package kr.gcare.service;

public class ProfileSubmissionInput {
    public Long expectedRevision;
    /** Optional memo recorded in the same transaction as the submission (ICARE-58). */
    public WorkNoteDraft note;
}
