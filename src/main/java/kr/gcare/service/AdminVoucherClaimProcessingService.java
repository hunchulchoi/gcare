package kr.gcare.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.LocalDate;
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
 * Administrator decisions on voucher claims (ICARE-40): approve, reject and bulk approve of SUBMITTED claims, and payout records of
 * approved claims (ICARE-41, {@link #recordPayout}).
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
    static final long MAX_AMOUNT=1_000_000_000_000L;
    public static final String REJECT_FIELD="voucherClaimRejectReason";
    public static final String CONFLICT="VOUCHER_CLAIM_STATE_CONFLICT";
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private final AdminVoucherClaimRepository repository;private final VoucherClaimStatusPolicy states;private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;private final ActionNotifier notifier;private final WorkNoteService notes;private final VoucherPayoutViews payoutViews;
    public AdminVoucherClaimProcessingService(AdminVoucherClaimRepository repository,VoucherClaimStatusPolicy states,AccessPolicy access,
            SensitiveFieldCipher cipher,ActionNotifier notifier,WorkNoteService notes,VoucherPayoutViews payoutViews) {
        this.repository=repository;this.states=states;this.access=access;this.cipher=cipher;this.notifier=notifier;this.notes=notes;this.payoutViews=payoutViews;
    }

    /** Result of a payout call: {@code created} is false when the same Idempotency-Key was replayed. */
    public static final class PayoutResult {
        public final Map<String,Object> value;public final boolean created;
        PayoutResult(Map<String,Object> value,boolean created){this.value=value;this.created=created;}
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

    /**
     * Records a payout of an APPROVED claim (the claim becomes PAID) or, for a PAID claim, a correction record that supersedes the latest one.
     * The claim row is locked, so concurrent calls get consecutive sequence numbers; the same Idempotency-Key and content replays the stored record.
     * Only the first payout notifies the claimant; a correction writes an audit entry and an optional work note only.
     */
    public PayoutResult recordPayout(Authentication auth,String claimId,String key,AdminVoucherPayoutInput input) {
        String admin=administrator(auth);
        if(claimId==null||!claimId.matches(UUID_PATTERN))throw new VoucherClaimFailure(400,"INVALID_ADMIN_VOUCHER_CLAIM_ID");
        if(key==null||!key.matches(UUID_PATTERN))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT_REQUEST_KEY");
        if(input==null)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT");
        LocalDate paidOn=paidOn(input.paidOn);long amount=amount(input.amount);
        String reference=input.transferReference==null||input.transferReference.trim().isEmpty()?null:input.transferReference.trim();
        if(reference!=null&&!reference.matches("[\\p{L}\\p{N} ._/#-]{1,64}"))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT");
        String difference=input.differenceReason==null?"":input.differenceReason.trim();
        if(difference.length()>REASON_MAX)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT");
        requireNote(input.note);
        VoucherClaim claim=repository.lockClaim(claimId);
        if(claim==null)throw new VoucherClaimFailure(404,"VOUCHER_CLAIM_NOT_FOUND");
        String reasonText=amount==claim.getTotalAmount()?null:difference;
        String fingerprint=fingerprint(paidOn+"|"+amount+"|"+(reference==null?"":reference)+"|"+(reasonText==null?"":reasonText));
        VoucherPayout existing=repository.payoutByKey(claimId,key);
        if(existing!=null) {
            if(!existing.getRequestFingerprint().equals(fingerprint))throw new VoucherClaimFailure(409,"VOUCHER_PAYOUT_KEY_CONFLICT");
            return new PayoutResult(payoutValue(claim,existing,false,null),false);
        }
        String before=claim.getStatus();
        boolean first=VoucherClaim.APPROVED.equals(before);
        if(!first&&!VoucherClaim.PAID.equals(before)||first&&!states.allows(before,VoucherClaim.PAID,"ADMIN"))throw new VoucherClaimFailure(409,CONFLICT);
        if(reasonText!=null&&reasonText.isEmpty())throw new VoucherClaimFailure(400,"VOUCHER_PAYOUT_DIFFERENCE_REASON_REQUIRED");
        List<VoucherPayout> history=repository.payouts(claimId);
        VoucherPayout latest=history.isEmpty()?null:history.get(history.size()-1);
        String payoutId=UUID.randomUUID().toString();
        VoucherPayout payout=new VoucherPayout(payoutId,claimId,latest==null?1:latest.getSequenceNo()+1,paidOn,amount,reference,
            reasonText==null?null:cipher.encrypt(reasonText,payoutId,claim.getMemberId(),VoucherPayoutViews.DIFFERENCE_FIELD),key,fingerprint,admin,latest==null?null:latest.getPayoutId());
        repository.insert(payout);
        Map<String,Object> preview=null;
        if(first) {
            claim.changeStatus(VoucherClaim.PAID,new Date());
            preview=notifier.voucherClaim("VOUCHER_CLAIM_PAID",claimId,claim.getMemberId());
        }
        repository.audit(AdminAuditLog.stateChange(admin,AdminVoucherClaimRepository.AUDIT_TYPE,claimId,first?"PAY":"CORRECT_PAYOUT",repository.auditCount(claimId),before,VoucherClaim.PAID));
        notes.appendLinked(admin,"ADMIN",WorkNoteSubjectType.VOUCHER_CLAIM,claimId,VoucherClaimService.caseKey(claimId),first?"VOUCHER_CLAIM_PAID":"PAYOUT_CORRECTED",first?claimId:payoutId,input.note);
        return new PayoutResult(payoutValue(claim,payout,true,preview),true);
    }

    private Map<String,Object> payoutValue(VoucherClaim claim,VoucherPayout payout,boolean changed,Map<String,Object> preview) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("claimId",claim.getClaimId());value.put("status",claim.getStatus());value.put("changed",changed);
        value.put("payout",payoutViews.view(payout,claim.getMemberId(),isLatest(claim.getClaimId(),payout)));
        value.put("notificationPreviews",preview==null?Collections.emptyList():Collections.singletonList(preview));
        return value;
    }
    private boolean isLatest(String claimId,VoucherPayout payout) {
        List<VoucherPayout> history=repository.payouts(claimId);
        return !history.isEmpty()&&history.get(history.size()-1).getPayoutId().equals(payout.getPayoutId());
    }
    private static LocalDate paidOn(String text) {
        try {
            LocalDate date=LocalDate.parse(text==null?"":text);
            if(date.isAfter(LocalDate.now(AdminVoucherClaimService.ZONE))||date.getYear()<2000)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT");
            return date;
        } catch(DateTimeException invalid) { throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT"); }
    }
    private static long amount(String text) {
        try {
            long value=Long.parseLong(text==null?"":text.trim());
            if(value<1||value>MAX_AMOUNT)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT");
            return value;
        } catch(NumberFormatException invalid) { throw new VoucherClaimFailure(400,"INVALID_VOUCHER_PAYOUT"); }
    }
    private static String fingerprint(String text) {
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder();for(byte b:digest)hex.append(String.format("%02x",b));return hex.toString();
        } catch(NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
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
