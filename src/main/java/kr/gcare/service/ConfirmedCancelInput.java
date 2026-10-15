package kr.gcare.service;

/** Body of a party's cancellation of a CONFIRMED match (ICARE-27): required reason (stored encrypted) and an optional linked memo. */
public class ConfirmedCancelInput {
    public static final int REASON_MAX=500;
    public String reason;
    public WorkNoteDraft note;
}
