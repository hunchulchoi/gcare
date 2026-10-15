package kr.gcare.service;

import java.time.LocalDate;
import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.satisfaction.*;
import kr.gcare.persistence.match.MatchRequest;
import kr.gcare.persistence.voucher.VoucherClaimRepository;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class SatisfactionReviewService {
    // Development candidates only; reporting does not decide fault, publication or voucher eligibility.
    private static final Set<String> CANDIDATE_REASONS=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "CAREGIVER_NO_SHOW","CAREGIVER_TARDY_REFUSAL","USER_EMERGENCY","CHILD_ILLNESS","MUTUAL_CANCEL")));
    private static final String TEXT_FIELD="satisfactionReviewText";
    private final SatisfactionReviewRepository repository;private final AccessPolicy access;
    private final ConsentService consents;private final SensitiveFieldCipher cipher;
    private final VoucherEligibleUserService voucherUsers;private final VoucherClaimRepository claims;
    public SatisfactionReviewService(SatisfactionReviewRepository repository,AccessPolicy access,ConsentService consents,SensitiveFieldCipher cipher,
            VoucherEligibleUserService voucherUsers,VoucherClaimRepository claims){
        this.repository=repository;this.access=access;this.consents=consents;this.cipher=cipher;this.voucherUsers=voucherUsers;this.claims=claims;
    }
    @Transactional public Map<String,Object> create(Authentication auth,String id,SatisfactionReviewInput input) {
        String actor=actor(auth);identifier(id);consents.requireRequiredConsents(auth);
        MatchRequest request=source(id,actor,true);Date now=new Date();eligible(request,now);
        if(repository.find(id)!=null)throw new SatisfactionReviewFailure(409,"SATISFACTION_REVIEW_ALREADY_EXISTS");
        validate(input);byte[] text=cipher.encrypt(input.reviewText,id,actor,TEXT_FIELD);
        SatisfactionReview review=new SatisfactionReview(request,actor,input.usageFlag,input.unusedReasonCode,input.score,text,now);
        repository.insert(review);return view(review);
    }
    public Map<String,Object> get(Authentication auth,String id) {
        String actor=actor(auth);identifier(id);consents.requireRequiredConsents(auth);
        MatchRequest request=source(id,actor,false);eligible(request,new Date());SatisfactionReview review=repository.find(id);
        if(review==null||!actor.equals(review.getReviewerMemberId()))throw new SatisfactionReviewFailure(404,"SATISFACTION_REVIEW_NOT_FOUND");
        return view(review);
    }
    private MatchRequest source(String id,String actor,boolean lock) {
        MatchRequest request=repository.source(id,actor,lock);
        if(request==null)throw new SatisfactionReviewFailure(404,"MATCH_REQUEST_NOT_FOUND");return request;
    }
    private void eligible(MatchRequest request,Date now) {
        if(!"CONFIRMED".equals(request.getStatus())||!request.isUserConfirmed()||!request.isCaregiverConfirmed()||!repository.hasConfirmedSchedule(request))
            throw new SatisfactionReviewFailure(409,"MATCH_NOT_CONFIRMED");
        if(now.getTime()<request.getCareEndAt())throw new SatisfactionReviewFailure(400,"CARE_SCHEDULE_NOT_ENDED");
    }
    private String actor(Authentication auth) {
        if(!access.hasRole(auth,"USER"))throw new SatisfactionReviewFailure(403,"ACCESS_DENIED");
        String actor=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(actor.length()>255)throw new SatisfactionReviewFailure(400,"INVALID_MEMBER_ID");return actor;
    }
    private void identifier(String id) {
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new SatisfactionReviewFailure(400,"INVALID_MATCH_IDENTIFIER");
    }
    private void validate(SatisfactionReviewInput input) {
        if(input==null||!Arrays.asList("USED","UNUSED").contains(input.usageFlag))throw new SatisfactionReviewFailure(400,"INVALID_SATISFACTION_REVIEW_INPUT");
        if("USED".equals(input.usageFlag)) {
            if(input.score==null||input.score<1||input.score>5)throw new SatisfactionReviewFailure(400,"INVALID_SCORE");
            if(input.unusedReasonCode!=null)throw new SatisfactionReviewFailure(400,"INVALID_UNUSED_REASON");
        }else {
            if(input.score!=null)throw new SatisfactionReviewFailure(400,"INVALID_SCORE");
            if(input.unusedReasonCode==null||input.unusedReasonCode.trim().isEmpty())throw new SatisfactionReviewFailure(400,"UNUSED_REASON_REQUIRED");
            if(!CANDIDATE_REASONS.contains(input.unusedReasonCode))throw new SatisfactionReviewFailure(400,"INVALID_UNUSED_REASON");
        }
        if(input.reviewText!=null) {
            if(input.reviewText.length()>2000||!StandardCharsets.UTF_8.newEncoder().canEncode(input.reviewText))throw new SatisfactionReviewFailure(400,"INVALID_REVIEW_TEXT");
            for(int i=0;i<input.reviewText.length();i++){char character=input.reviewText.charAt(i);
                if(Character.isISOControl(character)&&character!='\n'&&character!='\r'&&character!='\t')throw new SatisfactionReviewFailure(400,"INVALID_REVIEW_TEXT");}
        }
    }
    /** Same rule as the claimable usage list (ICARE-39): approved voucher user today, completed USED review, not yet claimed. Account readiness is not part of it. */
    private boolean claimable(SatisfactionReview review) {
        return review.isCompleted()&&"USED".equals(review.getUsageFlag())&&voucherUsers.isEligible(review.getReviewerMemberId(),LocalDate.now(VoucherClaimService.ZONE))
            &&!claims.isClaimed(review.getMatchRequestId());
    }
    private Map<String,Object> view(SatisfactionReview review) {
        Map<String,Object> view=new LinkedHashMap<>();view.put("matchRequestId",review.getMatchRequestId());view.put("reviewerMemberId",review.getReviewerMemberId());
        view.put("caregiverId",review.getCaregiverId());view.put("usageFlag",review.getUsageFlag());view.put("unusedReasonCode",review.getUnusedReasonCode());view.put("score",review.getScore());
        view.put("reviewText",cipher.decrypt(review.getReviewText(),review.getMatchRequestId(),review.getReviewerMemberId(),TEXT_FIELD));
        view.put("completed",review.isCompleted());view.put("reviewedAt",review.getReviewedAt());view.put("completedAt",review.getCompletedAt());
        view.put("createdAt",review.getCreatedAt());view.put("updatedAt",review.getUpdatedAt());view.put("editable",false);view.put("policyFinal",false);
        view.put("voucherClaimEligible",claimable(review));view.put("voucherPolicyConnected",true);return view;
    }
}
