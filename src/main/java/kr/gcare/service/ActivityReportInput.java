package kr.gcare.service;

public class ActivityReportInput {
    public String activityFlag;
    public String inactiveReasonCode;
    /** Required by edits only; the revision the client last read. */
    public Long expectedRevision;
}
