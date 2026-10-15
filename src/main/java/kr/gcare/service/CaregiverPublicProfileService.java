package kr.gcare.service;

import java.io.IOException;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import kr.gcare.persistence.profile.*;
import kr.gcare.persistence.visibility.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approved public profile read model. Development assumptions: a publication is created in the transaction that completes approval and
 * again when the visibility rule changes; rows are never updated, and a row is served only while the caregiver is currently approved
 * on the same submission. Search summary and detail share the stored fields so one visibility rule applies to both.
 */
@Service @Transactional(readOnly=true)
public class CaregiverPublicProfileService {
    private final CaregiverProfilePublicRepository repository;
    private final ProfileVisibilityRepository rules;
    private final CaregiverApprovalService approval;
    private final SensitiveFieldCipher cipher;
    private final AccessPolicy access;
    private final ConsentService consents;
    private final SatisfactionAggregateService satisfaction;
    private final ObjectMapper json=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    public CaregiverPublicProfileService(CaregiverProfilePublicRepository repository,ProfileVisibilityRepository rules,CaregiverApprovalService approval,
            SensitiveFieldCipher cipher,AccessPolicy access,ConsentService consents,SatisfactionAggregateService satisfaction) {
        this.repository=repository;this.rules=rules;this.approval=approval;this.cipher=cipher;this.access=access;this.consents=consents;this.satisfaction=satisfaction;
    }
    /** Publishes the caregiver's currently approved submission under the current visibility rule unless that exact publication is already the latest. */
    @Transactional public void publishIfApproved(String caregiver) {
        String submissionId=approval.currentApprovedSubmissionId(caregiver);ProfileVisibilityRule rule=rules.current(false);
        if(submissionId==null||rule==null)return;
        CaregiverProfilePublic latest=repository.latestForSubmission(submissionId);
        if(latest!=null&&latest.getRuleRevision()==rule.getRevision())return;
        CaregiverProfileRevision submission=repository.submission(submissionId);
        Map<String,Object> source=read(cipher.decrypt(submission.getPayload(),submissionId,caregiver,"submittedProfilePayload"));
        Map<String,Object> visible=new LinkedHashMap<>();
        for(String field:rule.getVisibleFields())if(source.get(field)!=null)visible.put(field,source.get(field));
        String id=UUID.randomUUID().toString();
        repository.insert(new CaregiverProfilePublic(id,submission,repository.nextVersion(caregiver),rule.getRevision(),rule.getPolicyVersion(),
            cipher.encrypt(write(visible),id,caregiver,"publicProfileFields")));
    }
    /** Re-applies the current visibility rule to every currently approved caregiver; history rows are kept. */
    @Transactional public void republishAll() {
        for(String caregiver:repository.reviewedMembers())publishIfApproved(caregiver);
    }
    public Map<String,Object> view(Authentication auth,String caregiver) {
        boolean admin=access.hasRole(auth,"ADMIN");
        if(!admin&&!access.hasRole(auth,"USER"))throw new CaregiverPublicProfileFailure(403,"ACCESS_DENIED");
        if(caregiver==null||!caregiver.matches("[A-Za-z0-9][A-Za-z0-9._@:-]{0,254}"))throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_IDENTIFIER");
        if(!admin)consents.requireRequiredConsents(auth);
        String approved=approval.currentApprovedSubmissionId(caregiver);
        CaregiverProfilePublic row=admin?repository.latestForMember(caregiver):approved==null?null:repository.latestForSubmission(approved);
        if(row==null)throw new CaregiverPublicProfileFailure(404,"PUBLIC_PROFILE_NOT_FOUND");
        Map<String,Object> result=new LinkedHashMap<>();result.put("caregiverId",caregiver);result.put("publishedAt",row.getPublishedAt().getTime());
        result.put("fields",read(cipher.decrypt(row.getFields(),row.getPublicId(),caregiver,"publicProfileFields")));
        result.put("satisfaction",satisfaction.summary(caregiver).toView());
        if(admin) {
            result.put("active",approved!=null&&approved.equals(row.getSubmissionId())&&repository.latestForSubmission(approved).getPublicId().equals(row.getPublicId()));
            result.put("versionNo",row.getVersionNo());result.put("submissionId",row.getSubmissionId());
            result.put("ruleRevision",row.getRuleRevision());result.put("rulePolicyVersion",row.getRulePolicyVersion());
        }
        return result;
    }
    private Map<String,Object> read(String content) {
        try{return json.readValue(content,Map.class);}catch(IOException failure){throw new CaregiverPublicProfileFailure(503,"PUBLIC_PROFILE_STORAGE_UNAVAILABLE");}
    }
    private String write(Map<String,Object> value) {
        try{return json.writeValueAsString(value);}catch(IOException failure){throw new CaregiverPublicProfileFailure(503,"PUBLIC_PROFILE_STORAGE_UNAVAILABLE");}
    }
}
