package kr.gcare.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import kr.gcare.persistence.match.MatchRequest;
import kr.gcare.persistence.voucher.*;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Multi-usage voucher claims of an eligible USER (ICARE-39).
 *
 * <p>Gate order: role (403) -> request shape (400) -> required consents (403) -> idempotent replay -> voucher eligibility on the
 * Asia/Seoul date (403 VOUCHER_CLAIM_NOT_ELIGIBLE) -> payout account with a CLEAN bank book copy (409) -> amount rule (409) -> usages
 * (404 not own, 409 not claimable, 409 already claimed). The claimable list reports account readiness instead of failing.
 *
 * <p>개발 가정 (no agreed policy yet): at most {@value #MAX_ITEMS} usages per claim; one claim item per usage and the amount of an item is the
 * newest non-archived amount rule version of the claimant's category at submission (a fixed amount per usage, no formula);
 * only usages reviewed as USED are claimable; the activity report of the caregiver is not compared with the review;
 * an optional memo is stored as a linked work note (stage VOUCHER_CLAIM_SUBMITTED, event id = claim id);
 * the account consent and the CLEAN bank book copy are re-checked at submission; a SUBMITTED claim can be cancelled by the claimant, which frees its usages (usage lock) while claim and items stay as history.
 */
@Service
@Transactional(readOnly=true)
public class VoucherClaimService {
    public static final int MAX_ITEMS=50;
    static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
    @org.springframework.beans.factory.annotation.Autowired private kr.gcare.persistence.voucher.VoucherCategoryRepository categories;
    private final VoucherClaimRepository repository;private final VoucherEligibleUserService eligible;private final VoucherEligibleUserRepository eligibleUsers;
    private final VoucherAccountService accounts;private final VoucherAccountProofs proofs;private final ConsentService consents;private final AccessPolicy access;
    private final WorkNoteService notes;
    private final VoucherAmountPolicy amounts;private final VoucherClaimStatusPolicy states;private final SensitiveFieldCipher cipher;

    public VoucherClaimService(VoucherClaimRepository repository,VoucherEligibleUserService eligible,VoucherEligibleUserRepository eligibleUsers,
            VoucherAccountService accounts,VoucherAccountProofs proofs,ConsentService consents,AccessPolicy access,WorkNoteService notes,VoucherAmountPolicy amounts,VoucherClaimStatusPolicy states,SensitiveFieldCipher cipher) {
        this.repository=repository;this.eligible=eligible;this.eligibleUsers=eligibleUsers;this.accounts=accounts;this.proofs=proofs;
        this.consents=consents;this.access=access;this.notes=notes;this.amounts=amounts;this.states=states;this.cipher=cipher;
    }

    public static String caseKey(String claimId){return "VOUCHER_CLAIM:"+claimId;}

    /** Result of a submission: {@code created} is false when the same Idempotency-Key was replayed. */
    public static final class Submitted {
        public final Map<String,Object> value;public final boolean created;
        Submitted(Map<String,Object> value,boolean created){this.value=value;this.created=created;}
    }

    // ---- reads

    public Map<String,Object> claimable(Authentication auth,int page,int size,String query,String sort) {
        String member=claimant(auth);
        if(page<0||page>1000000||size<1||size>100)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_PAGE");
        String q=query==null?"":query.trim();if(q.length()>255)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_SEARCH");
        boolean ascending=ascending(sort,"careEndAt");
        consents.requireRequiredConsents(auth);requireEligible(member);
        long now=System.currentTimeMillis();
        VoucherEligibleUser user=eligibleUsers.find(member,false);VoucherAmountRule rule=user==null?null:amounts.ruleFor(user.getCategoryCode(),new Date());
        List<Map<String,Object>> items=new ArrayList<>();
        List<Object[]> rows=repository.claimable(member,now,q,ascending,page,size);
        List<String> caregiverIds=new ArrayList<>();for(Object[] row:rows)caregiverIds.add((String)row[1]);
        Map<String,String> names=labels.names(caregiverIds);int ordinal=page*size;
        String categoryName=categoryName(user==null?null:user.getCategoryCode());
        for(Object[] row:rows) {
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("matchRequestId",row[0]);item.put("caregiverId",row[1]);item.put("displayLabel",MemberLabels.label(names.get((String)row[1]),"돌보미",++ordinal));
            item.put("categoryName",categoryName);item.put("careStartAt",row[2]);item.put("careEndAt",row[3]);
            item.put("categoryCode",user.getCategoryCode());item.put("amount",rule==null?null:rule.getAmount());
            item.put("amountRuleId",rule==null?null:rule.getAmountRuleId());item.put("amountVersion",rule==null?null:rule.getAmountVersion());
            items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("items",items);result.put("total",repository.countClaimable(member,now,q));result.put("page",page);result.put("size",size);
        result.put("maxItemsPerClaim",MAX_ITEMS);result.put("categoryCode",user==null?null:user.getCategoryCode());
        result.put("categoryName",categoryName);
        result.put("unitAmount",rule==null?null:rule.getAmount());
        String versionId=accounts.currentVersionId(member);
        String reason=versionId==null?"NO_ACCOUNT":proofReady(versionId)?null:"PROOF_NOT_CLEAN";
        Map<String,Object> account=new LinkedHashMap<>();account.put("ready",reason==null);account.put("reason",reason);
        result.put("account",account);
        return result;
    }

    public Map<String,Object> list(Authentication auth,int page,int size,String sort) {
        String member=claimant(auth);
        if(page<0||page>1000000||size<1||size>100)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_PAGE");
        boolean ascending=ascending(sort,"submittedAt");
        consents.requireRequiredConsents(auth);
        List<Map<String,Object>> items=new ArrayList<>();
        for(VoucherClaim claim:repository.claims(member,ascending,page,size))items.add(header(claim));
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("items",items);result.put("total",repository.countClaims(member));result.put("page",page);result.put("size",size);
        return result;
    }

    public Map<String,Object> detail(Authentication auth,String claimId) {
        String member=claimant(auth);
        if(claimId==null||!claimId.matches(UUID_PATTERN))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_IDENTIFIER");
        consents.requireRequiredConsents(auth);
        VoucherClaim claim=repository.find(claimId);
        if(claim==null||!member.equals(claim.getMemberId()))throw new VoucherClaimFailure(404,"VOUCHER_CLAIM_NOT_FOUND");
        return full(claim);
    }

    // ---- submission

    @Transactional public Submitted submit(Authentication auth,String key,VoucherClaimInput input) {
        String member=claimant(auth);
        List<String> ids=validate(key,input);
        consents.requireRequiredConsents(auth);
        VoucherClaim existing=repository.byRequest(member,key);
        if(existing!=null)return replay(existing,ids,input);
        requireEligible(member);
        LocalDate today=LocalDate.now(ZONE);
        VoucherEligibleUser user=eligibleUsers.find(member,false);
        if(user==null||!user.isEligibleOn(today))throw new VoucherClaimFailure(403,"VOUCHER_CLAIM_NOT_ELIGIBLE");
        String versionId=accounts.currentVersionId(member);
        if(versionId==null)throw new VoucherClaimFailure(409,"VOUCHER_ACCOUNT_REQUIRED");
        requireAccountReady(auth,versionId);
        Date submittedAt=new Date();
        VoucherAmountRule rule=amounts.ruleFor(user.getCategoryCode(),submittedAt);
        if(rule==null)throw new VoucherClaimFailure(409,"VOUCHER_AMOUNT_RULE_MISSING");
        // Own rows are locked in id order: a concurrent claim of any of the same usages waits here and then sees the committed items.
        List<MatchRequest> locked=repository.lockOwned(member,ids);
        if(locked.size()!=ids.size())throw new VoucherClaimFailure(404,"MATCH_REQUEST_NOT_FOUND");
        existing=repository.byRequest(member,key);
        if(existing!=null)return replay(existing,ids,input);
        Set<String> met=repository.claimConditionsMet(member,System.currentTimeMillis(),ids);
        List<String> notClaimable=new ArrayList<>();for(String id:ids)if(!met.contains(id))notClaimable.add(id);
        if(!notClaimable.isEmpty())throw new VoucherClaimFailure(409,"VOUCHER_USAGE_NOT_CLAIMABLE",notClaimable);
        Set<String> claimed=repository.claimed(ids);
        if(!claimed.isEmpty())throw new VoucherClaimFailure(409,"VOUCHER_USAGE_ALREADY_CLAIMED",sorted(claimed));
        String claimId=UUID.randomUUID().toString();long total=0;for(MatchRequest request:locked)total+=amounts.lineAmount(rule,request);
        VoucherClaim claim=new VoucherClaim(claimId,member,key,fingerprint(ids),submittedAt,user.getCategoryCode(),user.getValidFrom(),user.getValidTo(),today,versionId,total,locked.size());
        repository.insert(claim);
        for(MatchRequest request:locked) {
            repository.lockUsage(request.getMatchRequestId(),claim,submittedAt);
            repository.insert(new VoucherClaimItem(UUID.randomUUID().toString(),claimId,request.getMatchRequestId(),request.getCaregiverId(),request.getCareStartAt(),request.getCareEndAt(),
                user.getCategoryCode(),rule.getAmountRuleId(),rule.getAmountVersion(),amounts.lineAmount(rule,request)));
        }
        repository.flush();
        notes.appendLinked(member,"USER",WorkNoteSubjectType.VOUCHER_CLAIM,claimId,caseKey(claimId),"VOUCHER_CLAIM_SUBMITTED",claimId,input.note);
        return new Submitted(full(claim),true);
    }

    // ---- cancellation

    /** Cancels the claimant's own SUBMITTED claim and frees its usages for a new claim; a repeated cancel returns the cancelled claim. */
    @Transactional public Map<String,Object> cancel(Authentication auth,String claimId) {
        String member=claimant(auth);
        if(claimId==null||!claimId.matches(UUID_PATTERN))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_IDENTIFIER");
        consents.requireRequiredConsents(auth);
        VoucherClaim claim=repository.lockClaim(claimId);
        if(claim==null||!member.equals(claim.getMemberId()))throw new VoucherClaimFailure(404,"VOUCHER_CLAIM_NOT_FOUND");
        if(VoucherClaim.CANCELLED.equals(claim.getStatus()))return full(claim);
        if(!states.allows(claim.getStatus(),VoucherClaim.CANCELLED,"USER"))throw new VoucherClaimFailure(409,"VOUCHER_CLAIM_NOT_CANCELLABLE");
        claim.changeStatus(VoucherClaim.CANCELLED,new Date());
        if(states.releasesUsages(VoucherClaim.CANCELLED))repository.releaseUsages(claimId);
        repository.flush();
        return full(claim);
    }

    /**
     * After a unique-constraint violation of {@link #submit}: the same key means another request of this claim won (replay),
     * otherwise a usage was claimed by a concurrent request.
     */
    public Submitted afterConflict(Authentication auth,String key,VoucherClaimInput input) {
        String member=claimant(auth);
        List<String> ids=validate(key,input);
        VoucherClaim existing=repository.byRequest(member,key);
        if(existing!=null)return replay(existing,ids,input);
        Set<String> claimed=repository.claimed(ids);
        throw new VoucherClaimFailure(409,"VOUCHER_USAGE_ALREADY_CLAIMED",sorted(claimed));
    }

    private Submitted replay(VoucherClaim existing,List<String> ids,VoucherClaimInput input) {
        if(!existing.getRequestFingerprint().equals(fingerprint(ids))||!notes.matchesLinked(WorkNoteSubjectType.VOUCHER_CLAIM,existing.getClaimId(),existing.getClaimId(),input.note))
            throw new VoucherClaimFailure(409,"VOUCHER_CLAIM_KEY_CONFLICT");
        return new Submitted(full(existing),false);
    }

    // ---- helpers

    private String claimant(Authentication auth) {
        if(!access.hasRole(auth,"USER"))throw new VoucherClaimFailure(403,"ACCESS_DENIED");
        String member=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(member.length()>255)throw new VoucherClaimFailure(400,"INVALID_MEMBER_ID");
        return member;
    }
    private void requireEligible(String member) {
        if(!eligible.isEligible(member,LocalDate.now(ZONE)))throw new VoucherClaimFailure(403,"VOUCHER_CLAIM_NOT_ELIGIBLE");
    }
    /** Submission-time re-check of the payout account: the collection consent is still agreed and the latest bank book copy is CLEAN. */
    private void requireAccountReady(Authentication auth,String versionId) {
        try { accounts.requireAccountConsent(auth); }
        catch(VoucherAccountFailure failure) { throw new VoucherClaimFailure(failure.getStatus(),failure.getCode()); }
        if(!proofReady(versionId))throw new VoucherClaimFailure(409,"VOUCHER_ACCOUNT_PROOF_REQUIRED");
    }
    private boolean proofReady(String versionId) {
        Map<String,Object> proof=proofs.latest(versionId);
        return proof!=null&&"CLEAN".equals(proof.get("scanStatus"));
    }
    private boolean ascending(String sort,String field) {
        if(sort==null||sort.trim().isEmpty())return false;
        String[] parts=sort.trim().split(",",2);
        if(parts.length!=2||!field.equals(parts[0].trim()))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_SORT");
        String direction=parts[1].trim().toLowerCase(Locale.ROOT);
        if(!"asc".equals(direction)&&!"desc".equals(direction))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_SORT");
        return "asc".equals(direction);
    }
    /** Validates the key and body and returns the sorted, distinct usage ids. */
    private List<String> validate(String key,VoucherClaimInput input) {
        if(key==null||!key.matches(UUID_PATTERN))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_REQUEST_KEY");
        if(input==null||input.matchRequestIds==null||input.matchRequestIds.isEmpty()||input.matchRequestIds.size()>MAX_ITEMS)throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_REQUEST");
        Set<String> distinct=new TreeSet<>();
        for(String id:input.matchRequestIds) {
            if(id==null||!id.matches(UUID_PATTERN)||!distinct.add(id))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_REQUEST");
        }
        if(!notes.validDraft(input.note))throw new VoucherClaimFailure(400,"INVALID_VOUCHER_CLAIM_NOTE");
        return new ArrayList<>(distinct);
    }
    private List<String> sorted(Collection<String> ids){List<String> list=new ArrayList<>(ids);Collections.sort(list);return list;}
    private static String fingerprint(List<String> sortedIds) {
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(String.join(",",sortedIds).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder();for(byte b:digest)hex.append(String.format("%02x",b));return hex.toString();
        } catch(NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }

    /** Display name of a voucher category, or null when the category row no longer exists. */
    private String categoryName(String code) {
        kr.gcare.persistence.voucher.VoucherCategory category=code==null?null:categories.find(code,false);
        return category==null?null:category.getName();
    }
    private Map<String,Object> header(VoucherClaim claim) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("claimId",claim.getClaimId());value.put("status",claim.getStatus());value.put("submittedAt",claim.getSubmittedAt().getTime());
        value.put("categoryCode",claim.getCategoryCode());value.put("categoryName",categoryName(claim.getCategoryCode()));
        value.put("eligibleValidFrom",claim.getEligibleValidFrom()==null?null:claim.getEligibleValidFrom().toString());
        value.put("eligibleValidTo",claim.getEligibleValidTo()==null?null:claim.getEligibleValidTo().toString());
        value.put("eligibleCheckedOn",claim.getEligibleCheckedOn().toString());
        value.put("cancelledAt",claim.getCancelledAt()==null?null:claim.getCancelledAt().getTime());
        value.put("accountVersionId",claim.getAccountVersionId());value.put("totalAmount",claim.getTotalAmount());value.put("itemCount",claim.getItemCount());
        return value;
    }
    private Map<String,Object> full(VoucherClaim claim) {
        Map<String,Object> value=header(claim);
        List<Map<String,Object>> items=new ArrayList<>();
        List<VoucherClaimItem> stored=repository.items(claim.getClaimId());
        List<String> caregiverIds=new ArrayList<>();for(VoucherClaimItem item:stored)caregiverIds.add(item.getCaregiverId());
        Map<String,String> names=labels.names(caregiverIds);int ordinal=0;
        for(VoucherClaimItem item:stored) {
            Map<String,Object> line=new LinkedHashMap<>();
            line.put("matchRequestId",item.getMatchRequestId());line.put("caregiverId",item.getCaregiverId());line.put("displayLabel",MemberLabels.label(names.get(item.getCaregiverId()),"돌보미",++ordinal));
            line.put("careStartAt",item.getCareStartAt());line.put("careEndAt",item.getCareEndAt());line.put("categoryCode",item.getCategoryCode());line.put("categoryName",categoryName(item.getCategoryCode()));
            line.put("amountRuleId",item.getAmountRuleId());line.put("amountVersion",item.getAmountVersion());line.put("lineAmount",item.getLineAmount());
            items.add(line);
        }
        value.put("items",items);
        VoucherPayout payout=repository.latestPayout(claim.getClaimId());
        Map<String,Object> paid=null;
        if(payout!=null){paid=new LinkedHashMap<>();paid.put("paidOn",payout.getPaidOn().toString());paid.put("amount",payout.getAmount());}
        value.put("payout",paid);
        value.put("decidedAt",claim.getDecidedAt()==null?null:claim.getDecidedAt().getTime());
        value.put("rejectReason",claim.getRejectReason()==null?null:cipher.decrypt(claim.getRejectReason(),claim.getClaimId(),claim.getMemberId(),AdminVoucherClaimProcessingService.REJECT_FIELD));
        return value;
    }
}
