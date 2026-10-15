package kr.gcare.service;

import java.util.Map;
import org.springframework.stereotype.Component;

/** Bank book copy handling of a voucher account version. Proof upload arrives in the next checkpoint. */
@Component
public class VoucherAccountProofs {
    /** Summary of the newest proof of a version, or null. */
    public Map<String,Object> latest(String versionId,String owner){return null;}
}
