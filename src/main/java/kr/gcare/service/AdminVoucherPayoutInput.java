package kr.gcare.service;

/**
 * Body of a payout record (ICARE-41). The values arrive as text so that a wrong type is answered with the same payout validation code
 * as any other invalid value; {@code paidOn} is {@code yyyy-MM-dd}.
 */
public class AdminVoucherPayoutInput {
    public String paidOn;
    public String amount;
    public String transferReference;
    public String differenceReason;
    public WorkNoteDraft note;
}
