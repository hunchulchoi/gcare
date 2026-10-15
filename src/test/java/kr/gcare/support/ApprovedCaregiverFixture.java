package kr.gcare.support;

import java.util.*;
import kr.gcare.persistence.consent.ConsentState;
import kr.gcare.security.MemberRole;
import kr.gcare.service.*;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import static kr.gcare.support.TestMembers.member;

/** Seeds synthetic caregivers through the real profile submission and admin review services so match requests target eligible caregivers. */
public final class ApprovedCaregiverFixture {
    private static final String POLICY="approved-caregiver-fixture-policy",CATEGORY="match-eligibility";
    private final ConfigurableEnvironment environment;private final JdbcTemplate jdbc;
    private final ConsentService consents;private final CaregiverProfileService profiles;
    private final ReviewCategoryService categories;private final ReviewDecisionService decisions;
    private final Authentication admin=member("fixture-review-admin","Synthetic",MemberRole.ADMIN);
    private final Set<String> approved=new HashSet<>();
    private final Map<String,String> submissions=new HashMap<>(),previous=new HashMap<>(),publications=new HashMap<>();
    private final Map<String,Long> revisions=new HashMap<>();
    private java.util.function.Consumer<CaregiverProfileInput> customizer=i->{};
    public ApprovedCaregiverFixture(ApplicationContext context,JdbcTemplate jdbc) {
        environment=(ConfigurableEnvironment)context.getEnvironment();this.jdbc=jdbc;
        consents=context.getBean(ConsentService.class);profiles=context.getBean(CaregiverProfileService.class);
        categories=context.getBean(ReviewCategoryService.class);decisions=context.getBean(ReviewDecisionService.class);
        Map<String,Object> policy=new HashMap<>();
        policy.put("gcare.profile.required-fields","NONE");policy.put("gcare.profile.submission-policy-version","fixture-submission-v1");
        policy.put("gcare.review.criteria-publication-policy-version","fixture-criteria-v1");
        policy.put("gcare.review.decision-policy-version","fixture-decision-v1");
        policy.put("gcare.review.decision-authority","ROLE_ADMIN");policy.put("gcare.review.approval-validity-mode","EXPLICIT_RANGE");
        environment.getPropertySources().addFirst(new MapPropertySource(POLICY,policy));
    }
    /** Seeds a current, unexpired APPROVE decision once per caregiver. */
    public synchronized void approve(String caregiverId) {
        if(approved.add(caregiverId))decide(caregiverId,"APPROVE","2000-01-01","2999-12-31");
    }
    /** Appends a decision on the caregiver's latest submission; APPROVE requires an explicit range in this fixture. */
    public void decide(String caregiverId,String result,String validFrom,String validTo){decide(caregiverId,CATEGORY,result,validFrom,validTo);}
    public synchronized void decide(String caregiverId,String category,String result,String validFrom,String validTo) {
        if(!submissions.containsKey(caregiverId))resubmit(caregiverId);
        String publication=publications.get(category);
        if(publication==null) {
            ReviewCategoryInput definition=new ReviewCategoryInput();definition.expectedRevision=-1L;definition.name="합성 매칭 자격";definition.targetKind="PROFILE";
            categories.save(admin,category,definition);ReviewCategoryPublicationInput publish=new ReviewCategoryPublicationInput();
            publish.expectedRevision=0L;publish.policyVersion="fixture-criteria-v1";
            publication=(String)categories.publish(admin,category,publish).value.get("publicationId");publications.put(category,publication);
        }
        String submission=submissions.get(caregiverId),item=submission+":"+publication;
        ReviewDecisionInput input=new ReviewDecisionInput();input.categoryCode=category;input.categoryPublicationId=publication;
        input.result=result;input.reason="합성 심사";input.policyVersion="fixture-decision-v1";
        input.expectedPreviousDecisionId=previous.get(item);input.validFrom=validFrom;input.validTo=validTo;
        String id=UUID.randomUUID().toString();decisions.save(admin,submission,id,input);previous.put(item,id);
    }
    /** Fills extra profile fields on later submissions, e.g. to verify visibility filtering. */
    public void customizeProfile(java.util.function.Consumer<CaregiverProfileInput> value){customizer=value;}
    /** Creates a new profile submission without any review decision. */
    public synchronized void resubmit(String caregiverId) {
        Authentication caregiver=member(caregiverId,"Synthetic",MemberRole.CAREGIVER);
        for(Map<String,Object> row:jdbc.queryForList("select item_code,max(document_version) as version from gcare_consent_document "
                +"where required=true and published=true and audience in ('CAREGIVER','BOTH') group by item_code"))
            consents.changeOwn(caregiver,(String)row.get("ITEM_CODE"),((Number)row.get("VERSION")).intValue(),ConsentState.AGREED,-1L);
        CaregiverProfileInput input=new CaregiverProfileInput();input.expectedRevision=revisions.getOrDefault(caregiverId,-1L);
        input.selfIntroduction="synthetic-"+UUID.randomUUID();customizer.accept(input);
        long revision=((Number)profiles.replace(caregiver,input).get("revision")).longValue();revisions.put(caregiverId,revision);
        ProfileSubmissionInput submitted=new ProfileSubmissionInput();submitted.expectedRevision=revision;
        submissions.put(caregiverId,(String)profiles.submit(caregiver,UUID.randomUUID().toString(),submitted).get("submissionId"));
    }
    public void cleanup(){clearData();environment.getPropertySources().remove(POLICY);}
    public void clearData() {
        for(String table:Arrays.asList("gcare_notification_attempt","gcare_notification_dispatch","gcare_notification_event","gcare_profile_public","gcare_review_decision","gcare_profile_submission_credential","gcare_profile_revision",
                "gcare_profile_working","gcare_review_category_event","gcare_review_category_pub","gcare_review_category"))
            if(!jdbc.queryForList("select table_name from information_schema.tables where table_name=?",table.toUpperCase(Locale.ROOT)).isEmpty())jdbc.update("delete from "+table);
    }
}
