package kr.gcare.service;

import java.util.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.review.*;
import kr.gcare.persistence.profile.CaregiverProfileRevision;
import kr.gcare.persistence.credential.CredentialDoc;
import kr.gcare.persistence.notification.NotificationEvent;
import kr.gcare.persistence.notification.NotificationEventRepository;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import kr.gcare.security.*;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class ReviewDecisionService {
    private final ReviewDecisionRepository repository;
    private final ReviewCategoryRepository categories;
    private final AccessPolicy access;
    private final SensitiveFieldCipher cipher;
    private final Environment environment;
    private final NotificationEventRepository notifications;
    private final WorkNoteService notes;
    private final CaregiverPublicProfileService publicProfiles;
    private final ActionNotifier notifier;
    public ReviewDecisionService(ReviewDecisionRepository repository,ReviewCategoryRepository categories,AccessPolicy access,SensitiveFieldCipher cipher,Environment environment,NotificationEventRepository notifications,WorkNoteService notes,CaregiverPublicProfileService publicProfiles,ActionNotifier notifier) {
        this.notifier=notifier;this.publicProfiles=publicProfiles;this.repository=repository;this.categories=categories;this.access=access;this.cipher=cipher;this.environment=environment;
        this.notifications=notifications;this.notes=notes;
    }
    public static final class Saved {
        public final Map<String,Object> value;public final boolean created;
        private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}
    }
    private String admin(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw failure(403,"ACCESS_DENIED");
        String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();if(id.length()>255)throw failure(400,"INVALID_REVIEWER_ID");return id;
    }
    private void uuid(String id) {
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw failure(400,"INVALID_REVIEW_DECISION_IDENTIFIER");
    }
    private void input(ReviewDecisionInput i) {
        if(i==null||i.categoryCode==null||!i.categoryCode.matches("[A-Za-z0-9_-]{1,64}")
                ||!Arrays.asList("APPROVE","SUPPLEMENT","REJECT").contains(i.result)||i.reason==null||i.reason.trim().isEmpty()
                ||i.reason.length()>4000||!StandardCharsets.UTF_8.newEncoder().canEncode(i.reason)
                ||i.policyVersion==null||!i.policyVersion.matches("[A-Za-z0-9_-]{1,64}"))throw failure(400,"INVALID_REVIEW_DECISION_INPUT");
        uuid(i.categoryPublicationId);if(i.credentialId!=null)uuid(i.credentialId);if(i.expectedPreviousDecisionId!=null)uuid(i.expectedPreviousDecisionId);
        for(int n=0;n<i.reason.length();n++)if(Character.isISOControl(i.reason.charAt(n))&&i.reason.charAt(n)!='\n'&&i.reason.charAt(n)!='\t')throw failure(400,"INVALID_REVIEW_DECISION_REASON");
        if((i.validFrom==null)!=(i.validTo==null)||!"APPROVE".equals(i.result)&&(i.validFrom!=null||i.validTo!=null))throw failure(400,"INVALID_REVIEW_DECISION_VALIDITY");
        if(i.validFrom!=null) {
            LocalDate from=date(i.validFrom),to=date(i.validTo);if(to.isBefore(from))throw failure(400,"INVALID_REVIEW_DECISION_VALIDITY");
        }
        if(!notes.validDraft(i.note))throw failure(400,"INVALID_REVIEW_DECISION_NOTE");
    }
    private LocalDate date(String value) {
        try {if(!value.matches("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new DateTimeParseException("Invalid date",value,0);return LocalDate.parse(value);}
        catch(DateTimeParseException failure){throw failure(400,"INVALID_REVIEW_DECISION_VALIDITY");}
    }
    private CaregiverProfileRevision submission(String id,boolean lock) {
        uuid(id);CaregiverProfileRevision value=repository.submission(id,lock);if(value==null)throw failure(404,"PROFILE_SUBMISSION_NOT_FOUND");return value;
    }
    private void requireSubmission(String id) {
        uuid(id);if(!repository.hasSubmission(id))throw failure(404,"PROFILE_SUBMISSION_NOT_FOUND");
    }
    private String policyVersion() {
        String value=environment.getProperty("gcare.review.decision-policy-version");return value!=null&&value.matches("[A-Za-z0-9_-]{1,64}")?value:null;
    }
    private String validityMode() {
        String value=environment.getProperty("gcare.review.approval-validity-mode");return Arrays.asList("EXPLICIT_RANGE","NO_EXPIRY").contains(value)?value:null;
    }
    public Map<String,Object> policy(Authentication auth,String source) {
        admin(auth);requireSubmission(source);String version=policyVersion(),mode=validityMode();
        Map<String,Object> result=new LinkedHashMap<>();result.put("policyVersion",version);result.put("approvalValidityMode",mode);
        result.put("decisionAvailable",version!=null&&mode!=null&&"ROLE_ADMIN".equals(environment.getProperty("gcare.review.decision-authority")));return result;
    }
    public Map<String,Object> detail(Authentication auth,String source,String id) {
        admin(auth);uuid(source);uuid(id);ReviewDecision value=repository.find(id);
        if(value==null||!source.equals(value.getSubmission().getSubmissionId()))throw failure(404,"REVIEW_DECISION_NOT_FOUND");return view(value);
    }
    public Map<String,Object> history(Authentication auth,String source,int page,int size,String query,String result,String code,String sort,String publicationId,String credentialId) {
        admin(auth);requireSubmission(source);if(page<0||page>1000000||size<1||size>100)throw failure(400,"INVALID_REVIEW_DECISION_PAGE");
        ReviewDecisionSearch search;try{search=new ReviewDecisionSearch(query,result,code,sort,publicationId,credentialId);}catch(IllegalArgumentException ignored){throw failure(400,"INVALID_REVIEW_DECISION_SEARCH");}
        List<Map<String,Object>> items=new ArrayList<>();
        String[] names={"decisionId","submissionId","memberId","categoryCode","categoryPublicationId","categoryName","targetKind","credentialId",
            "previousDecisionId","decisionNo","result","policyVersion","reviewerMemberId","validFrom","validTo","decidedAt"};
        for(Object[] row:repository.list(source,search,page,size)) {
            Map<String,Object> item=new LinkedHashMap<>();for(int n=0;n<names.length;n++)item.put(names[n],row[n]);items.add(item);
        }
        Map<String,Object> response=new LinkedHashMap<>();response.put("items",items);response.put("total",repository.count(source,search));response.put("page",page);response.put("size",size);return response;
    }
    @Transactional public Saved save(Authentication auth,String source,String id,ReviewDecisionInput i) {
        String actor=admin(auth);uuid(id);input(i);
        if(!"ROLE_ADMIN".equals(environment.getProperty("gcare.review.decision-authority")))throw failure(503,"REVIEW_DECISION_AUTHORITY_UNAVAILABLE");
        CaregiverProfileRevision submitted=submission(source,true);
        ReviewDecision replay=repository.find(id);
        if(replay!=null) {
            if(!source.equals(replay.getSubmission().getSubmissionId())||!actor.equals(replay.getReviewerMemberId())||!matches(replay,i)
                    ||!notes.matchesLinked(WorkNoteSubjectType.REVIEW_DECISION,id,id,i.note))throw failure(409,"REVIEW_DECISION_KEY_CONFLICT");
            Map<String,Object> again=view(replay);again.put("notificationPreviews",Collections.emptyList());return new Saved(again,false);
        }
        String policy=policyVersion(),mode=validityMode();
        if(policy==null||mode==null)throw failure(503,"REVIEW_DECISION_POLICY_UNAVAILABLE");
        if(!policy.equals(i.policyVersion))throw failure(409,"REVIEW_DECISION_POLICY_CHANGED");
        if("APPROVE".equals(i.result)&&("EXPLICIT_RANGE".equals(mode)?i.validFrom==null:i.validFrom!=null))throw failure(400,"INVALID_REVIEW_DECISION_VALIDITY");
        ReviewCategoryPublication criteria=categories.publication(i.categoryCode,i.categoryPublicationId);
        if(criteria==null)throw failure(404,"REVIEW_CATEGORY_PUBLICATION_NOT_FOUND");
        if(!Arrays.asList("PROFILE","CREDENTIAL").contains(criteria.getTargetKind()))throw failure(503,"REVIEW_DECISION_TARGET_POLICY_UNAVAILABLE");
        if("PROFILE".equals(criteria.getTargetKind())&&i.credentialId!=null||"CREDENTIAL".equals(criteria.getTargetKind())&&i.credentialId==null)throw failure(400,"INVALID_REVIEW_DECISION_TARGET");
        List<String> files=repository.submittedCredentials(source);CredentialDoc target=null;
        if(i.credentialId!=null&&!files.contains(i.credentialId))throw failure(404,"REVIEW_CREDENTIAL_NOT_SUBMITTED");
        for(String file:files) {
            CredentialDoc value=repository.credential(file);
            if(value==null||!submitted.getMemberId().equals(value.getMemberId()))throw failure(503,"REVIEW_CREDENTIAL_REFERENCE_INVALID");
            if(file.equals(i.credentialId))target=value;
            if("APPROVE".equals(i.result)&&("PROFILE".equals(criteria.getTargetKind())||file.equals(i.credentialId))
                    &&(value.isArchived()||!"CLEAN".equals(value.getScanStatus())))throw failure(423,"REVIEW_CREDENTIAL_NOT_READY");
        }
        String item=i.categoryPublicationId+":"+(i.credentialId==null?"PROFILE":i.credentialId);
        ReviewDecision previous=repository.latest(source,item);
        if(!Objects.equals(i.expectedPreviousDecisionId,previous==null?null:previous.getDecisionId()))throw failure(409,"REVIEW_DECISION_PREVIOUS_CONFLICT");
        long number=previous==null?1:Math.addExact(previous.getDecisionNo(),1);
        byte[] reason=cipher.encrypt(i.reason,id,submitted.getMemberId(),"reviewDecisionReason");
        ReviewDecision decision=new ReviewDecision(id,submitted,criteria,target,previous,item,number,i.result,reason,policy,actor,i.validFrom,i.validTo);
        repository.insert(decision);NotificationEvent event=new NotificationEvent(decision);notifications.insert(event);
        publicProfiles.publishIfApproved(submitted.getMemberId());
        notes.appendLinked(actor,"ADMIN",WorkNoteSubjectType.REVIEW_DECISION,id,ProfileSubmissionNoteSubjects.caseKey(source),"REVIEW_"+i.result,id,i.note);
        Map<String,Object> saved=view(decision);
        // Demo only: the content of the notice the caregiver will receive, so the reviewer can see what it says. No contact or recipient id.
        Map<String,Object> preview=notifier.preview(event.getEventId(),event.getEventKind(),"CAREGIVER");
        saved.put("notificationPreviews",preview==null?Collections.emptyList():Collections.singletonList(preview));
        return new Saved(saved,true);
    }
    private boolean matches(ReviewDecision d,ReviewDecisionInput i) {
        return d.getPublication().getCode().equals(i.categoryCode)&&d.getPublication().getPublicationId().equals(i.categoryPublicationId)
            &&Objects.equals(d.getCredentialId(),i.credentialId)&&Objects.equals(d.getPreviousDecisionId(),i.expectedPreviousDecisionId)
            &&d.getResult().equals(i.result)&&d.getPolicyVersion().equals(i.policyVersion)&&Objects.equals(d.getValidFrom(),i.validFrom)
            &&Objects.equals(d.getValidTo(),i.validTo)&&reason(d).equals(i.reason);
    }
    private String reason(ReviewDecision d){return cipher.decrypt(d.getReason(),d.getDecisionId(),d.getSubmission().getMemberId(),"reviewDecisionReason");}
    private Map<String,Object> view(ReviewDecision d) {
        Map<String,Object> result=new LinkedHashMap<>();ReviewCategoryPublication p=d.getPublication();
        result.put("decisionId",d.getDecisionId());result.put("submissionId",d.getSubmission().getSubmissionId());result.put("memberId",d.getSubmission().getMemberId());
        result.put("categoryCode",p.getCode());result.put("categoryPublicationId",p.getPublicationId());result.put("categoryName",p.getName());result.put("targetKind",p.getTargetKind());
        result.put("credentialId",d.getCredentialId());result.put("previousDecisionId",d.getPreviousDecisionId());result.put("decisionNo",d.getDecisionNo());
        result.put("result",d.getResult());result.put("policyVersion",d.getPolicyVersion());result.put("reviewerMemberId",d.getReviewerMemberId());
        result.put("validFrom",d.getValidFrom());result.put("validTo",d.getValidTo());result.put("decidedAt",d.getDecidedAt());result.put("reason",reason(d));return result;
    }
    private ReviewDecisionFailure failure(int status,String code){return new ReviewDecisionFailure(status,code);}
}
