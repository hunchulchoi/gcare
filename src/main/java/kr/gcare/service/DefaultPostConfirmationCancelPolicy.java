package kr.gcare.service;

import org.springframework.stereotype.Component;

/** Before the care starts either party cancels freely with a reason; afterwards only an administrator can. A usage held by a voucher claim is never cancelled. */
@Component
public class DefaultPostConfirmationCancelPolicy implements PostConfirmationCancelPolicy {
    public String partyDenial(long careStartAt,long nowMillis,boolean voucherClaimed) {
        if(nowMillis>=careStartAt)return "MATCH_CANCEL_AFTER_START";
        return voucherClaimed?"MATCH_VOUCHER_CLAIMED":null;
    }
    public String adminDenial(boolean voucherClaimed){return voucherClaimed?"MATCH_VOUCHER_CLAIMED":null;}
}
