package kr.gcare.service;

import java.util.LinkedHashMap;
import java.util.Map;
import kr.gcare.persistence.voucher.*;
import org.springframework.stereotype.Component;

/** Read-only summary of the bank book copy of an account version (no file name, no content). */
@Component
public class VoucherAccountProofs {
    private final VoucherAccountRepository repository;
    public VoucherAccountProofs(VoucherAccountRepository repository){this.repository=repository;}

    /** Summary of the newest proof of a version, or null. */
    public Map<String,Object> latest(String versionId) {
        VoucherAccountProof proof=repository.latestProof(versionId);
        return proof==null?null:view(proof);
    }

    public Map<String,Object> view(VoucherAccountProof proof) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("proofId",proof.getProofId());value.put("proofNo",proof.getProofNo());value.put("scanStatus",proof.getScanStatus());
        value.put("mediaType",proof.getMediaType());value.put("byteSize",proof.getByteSize());value.put("createdAt",proof.getCreatedAt().getTime());
        value.put("image","image/png".equals(proof.getMediaType())||"image/jpeg".equals(proof.getMediaType()));
        return value;
    }
}
