package kr.gcare.service;

/** Body of the administrator cancellation (ICARE-28): required reason, optional expected status for stale detection, optional linked memo. */
public class AdminMatchRequestCancelInput {
    public String reason;
    public String expectedStatus;
    public WorkNoteDraft note;
}
