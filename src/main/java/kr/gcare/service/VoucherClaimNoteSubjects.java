package kr.gcare.service;

import java.util.Collections;
import kr.gcare.persistence.voucher.VoucherClaimRepository;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import org.springframework.stereotype.Component;

/** Work-note parties for a voucher claim: the claimant (role USER) plus administrators. */
@Component
public class VoucherClaimNoteSubjects implements WorkNoteSubjectResolver {
    private final VoucherClaimRepository claims;
    public VoucherClaimNoteSubjects(VoucherClaimRepository claims){this.claims=claims;}
    @Override public WorkNoteSubjectType type(){return WorkNoteSubjectType.VOUCHER_CLAIM;}
    @Override public Subject find(String id) {
        String owner=claims.owner(id);
        return owner==null?null:new Subject(VoucherClaimService.caseKey(id),true,Collections.singleton(owner),"USER",true);
    }
}
