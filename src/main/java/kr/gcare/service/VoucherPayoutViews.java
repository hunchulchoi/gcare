package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.voucher.VoucherPayout;
import kr.gcare.security.SensitiveFieldCipher;
import org.springframework.stereotype.Component;

/** Administrator views of payout records (ICARE-41), shared by the claim detail and the payout call. */
@Component
public class VoucherPayoutViews {
    public static final String DIFFERENCE_FIELD="voucherPayoutDifferenceReason";
    private final SensitiveFieldCipher cipher;
    public VoucherPayoutViews(SensitiveFieldCipher cipher){this.cipher=cipher;}

    /** One payout record with its decrypted difference reason; {@code effective} marks the latest record. */
    public Map<String,Object> view(VoucherPayout payout,String claimantId,boolean effective) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("payoutId",payout.getPayoutId());value.put("sequenceNo",payout.getSequenceNo());value.put("paidOn",payout.getPaidOn().toString());value.put("amount",payout.getAmount());
        value.put("transferReference",payout.getTransferReference());
        value.put("differenceReason",payout.getDifferenceReason()==null?null:cipher.decrypt(payout.getDifferenceReason(),payout.getPayoutId(),claimantId,DIFFERENCE_FIELD));
        value.put("actorMemberId",payout.getActorMemberId());value.put("createdAt",payout.getCreatedAt().getTime());
        value.put("supersedesPayoutId",payout.getSupersedesPayoutId());value.put("effective",effective);
        return value;
    }

    /** Summary of the effective payout against the claim total (difference = claim total - paid amount), or null without a payout. */
    public Map<String,Object> summary(VoucherPayout effective,long claimTotal) {
        if(effective==null)return null;
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("payoutId",effective.getPayoutId());value.put("sequenceNo",effective.getSequenceNo());value.put("paidOn",effective.getPaidOn().toString());
        value.put("amount",effective.getAmount());value.put("difference",claimTotal-effective.getAmount());
        return value;
    }
}
