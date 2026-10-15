package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.audit.AdminAuditLog;
import kr.gcare.persistence.voucher.*;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberPrincipal;
import kr.gcare.security.SensitiveFieldCipher;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administrator decisions on voucher claims (ICARE-40): approve, reject and bulk approve of SUBMITTED claims.
 *
 * <p>Every decision locks the claim row (PESSIMISTIC_WRITE), checks {@link VoucherClaimStatusPolicy} for the ADMIN role and, in the same
 * transaction, writes the new state, an {@link AdminAuditLog} entry (administrator, time, before/after state, claim id; no reason text), the
 * claimant's notification event and an optional linked work note. A repeated decision to the state the claim already has answers 200 with
 * {@code changed=false} and creates nothing; any other state is a 409.
 *
 * <p>개발 가정 (interim decisions, docs/policy-consultation.md section 2): the reject reason is required, at most {@value #REASON_MAX} characters and
 * stored encrypted on the claim; bulk approval takes at most {@value #BULK_MAX} distinct claims, reports a result per claim and keeps the claims that
 * could be approved (it is not all-or-nothing); a rejected claim keeps its usage lock (policy {@code releasesUsages}).
 */
@Service @Transactional
public class AdminVoucherClaimProcessingService {
    public static final int REASON_MAX=500,BULK_MAX=100;
    public static final String REJECT_FIELD="voucherClaimRejectReason";
    public static final String CONFLICT="VOUCHER_CLAIM_STATE_CONFLICT";
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private final AdminVoucherClaimRepository repository;private final VoucherClaimStatusPolicy states;private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;private final ActionNotifier notifier;private final WorkNoteService notes;
    public AdminVoucherClaimProcessingService(AdminVoucherClaimRepository repository,VoucherClaimStatusPolicy states,AccessPolicy access,
            SensitiveFieldCipher cipher,ActionNotifier notifier,WorkNoteService notes) {
        this.repository=repository;this.states=states;this.access=access;this.cipher=cipher;this.notifier=notifier;this.notes=notes;
    }

    /** Result of one decision; {@code changed} is false when the claim already had the target state. */
    private static final class Outcome {
        final VoucherClaim claim;final boolean changed;final Map<String,Object> preview;
        Outcome(VoucherClaim claim,boolean changed,Map<String,Object> preview){this.claim=claim;this.changed=changed;this.preview=preview;}
    }

    public Map<String,Object> approve(Authentication auth,String claimId,AdminVoucherClaimDecision input) {
        String admin=administrator(auth);
        WorkNoteDraft note=input==null?null:input.note;
        requireNote(note);
        return view(decide(admin,claimId,VoucherClaim.APPROVED,null,note));
    }

    public Map<String,Object> reject(Authentication auth,String claimId,AdminVoucherClaimDecision input) {
        String admin=administrator(auth);
        String reason=input==null||input.reason==null?"":input.reason.trim();
        if(reason.isEmpty()||reason.length()>REASON_MAX)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_REJECTION");
        requireNote(input.note);
        return view(decide(admin,claimId,VoucherClaim.REJECTED,reason,input.note));
    }

    /** Approves up to {@value #BULK_MAX} claims in id order (stable lock order); each id gets its own result. */
    public Map<String,Object> approveAll(Authentication auth,List<String> claimIds) {
        String admin=administrator(auth);
        if(claimIds==null||claimIds.isEmpty()||claimIds.size()>BULK_MAX)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_BULK");
        Set<String> distinct=new TreeSet<>();
        for(String id:claimIds)if(id==null||!id.matches(UUID_PATTERN)||!distinct.add(id))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_BULK");
        List<Map<String,Object>> results=new ArrayList<>();List<Map<String,Object>> previews=new ArrayList<>();int approved=0;
        for(String id:distinct) {
            Map<String,Object> row=new LinkedHashMap<>();row.put("claimId",id);
            try {
                Outcome outcome=decide(admin,id,VoucherClaim.APPROVED,null,null);
                row.put("result",outcome.changed?"APPROVED":"ALREADY_APPROVED");row.put("status",outcome.claim.getStatus());
                if(outcome.changed){approved++;if(outcome.preview!=null&&previews.isEmpty())previews.add(outcome.preview);}
            } catch(VoucherClaimFailure failure) {
                if(failure.getStatus()!=404&&failure.getStatus()!=409)throw failure;
                row.put("result",failure.getStatus()==404?"NOT_FOUND":"CONFLICT");
            }
            results.add(row);
        }
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("approved",approved);value.put("results",results);value.put("notificationPreviews",previews);
        return value;
    }

    private Outcome decide(String admin,String claimId,String target,String reason,WorkNoteDraft note) {
        if(claimId==null||!claimId.matches(UUID_PATTERN))throw new VoucherClaimFailure(400,"INVALID_ADMIN_VOUCHER_CLAIM_ID");
        VoucherClaim claim=repository.lockClaim(claimId);
        if(claim==null)throw new VoucherClaimFailure(404,"VOUCHER_CLAIM_NOT_FOUND");
        String before=claim.getStatus();
        if(target.equals(before))return new Outcome(claim,false,null);
        if(!states.allows(before,target,"ADMIN"))throw new VoucherClaimFailure(409,CONFLICT);
        claim.changeStatus(target,new Date());
        if(reason!=null)claim.protectRejectReason(cipher.encrypt(reason,claimId,claim.getMemberId(),REJECT_FIELD));
        if(states.releasesUsages(target))repository.releaseUsages(claimId);
        repository.audit(AdminAuditLog.stateChange(admin,AdminVoucherClaimRepository.AUDIT_TYPE,claimId,action(target),repository.auditCount(claimId),before,target));
        Map<String,Object> preview=notifier.voucherClaim("VOUCHER_CLAIM_"+target,claimId,claim.getMemberId());
        notes.appendLinked(admin,"ADMIN",WorkNoteSubjectType.VOUCHER_CLAIM,claimId,VoucherClaimService.caseKey(claimId),"VOUCHER_CLAIM_"+target,claimId,note);
        return new Outcome(claim,true,preview);
    }

    private static String action(String target){return VoucherClaim.APPROVED.equals(target)?"APPROVE":"REJECT";}
    private void requireNote(WorkNoteDraft note){if(!notes.validDraft(note))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_NOTE");}

    private Map<String,Object> view(Outcome outcome) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("claimId",outcome.claim.getClaimId());value.put("status",outcome.claim.getStatus());value.put("changed",outcome.changed);
        value.put("decidedAt",outcome.claim.getDecidedAt()==null?null:outcome.claim.getDecidedAt().getTime());
        value.put("notificationPreviews",outcome.preview==null?Collections.emptyList():Collections.singletonList(outcome.preview));
        return value;
    }

    private String administrator(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw new VoucherClaimFailure(403,"ACCESS_DENIED");
        String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(id.length()>255)throw new VoucherClaimFailure(400,"INVALID_MEMBER_ID");
        return id;
    }
}
