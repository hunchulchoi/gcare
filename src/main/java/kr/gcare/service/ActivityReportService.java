package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.activity.*;
import kr.gcare.persistence.match.MatchRequest;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class ActivityReportService {
    // Development candidates from ICARE-31; these codes do not decide fault, penalties or voucher eligibility.
    private static final Set<String> CANDIDATE_REASONS=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "USER_NO_SHOW","USER_REFUSAL","USER_PRE_CANCEL","CAREGIVER_EMERGENCY","CAREGIVER_ABSENT","WEATHER_DISASTER","HEALTH_EPIDEMIC")));
    private final ActivityReportRepository repository;private final AccessPolicy access;private final ConsentService consents;private final ReportEditPolicy policy;
    public ActivityReportService(ActivityReportRepository repository,AccessPolicy access,ConsentService consents,ReportEditPolicy policy){this.repository=repository;this.access=access;this.consents=consents;this.policy=policy;}
    @Transactional public Map<String,Object> create(Authentication auth,String id,ActivityReportInput input) {
        String actor=actor(auth);identifier(id);consents.requireRequiredConsents(auth);
        MatchRequest request=source(id,actor,true);Date now=new Date();eligible(request,now);
        if(repository.find(id)!=null)throw new ActivityReportFailure(409,"ACTIVITY_REPORT_ALREADY_EXISTS");
        validate(input);ActivityReport report=new ActivityReport(request,actor,input.activityFlag,input.inactiveReasonCode,now);
        repository.insert(report);return view(report);
    }
    /** Owner edit within the policy window; the replaced values are kept as an append-only revision. Conflicts: 409 stale revision, closed window, claimed usage. */
    @Transactional public Map<String,Object> update(Authentication auth,String id,ActivityReportInput input) {
        String actor=actor(auth);identifier(id);consents.requireRequiredConsents(auth);
        MatchRequest request=source(id,actor,true);Date now=new Date();eligible(request,now);
        ActivityReport report=repository.find(id);
        if(report==null||!actor.equals(report.getReporterMemberId()))throw new ActivityReportFailure(404,"ACTIVITY_REPORT_NOT_FOUND");
        validate(input);if(input.expectedRevision==null)throw new ActivityReportFailure(400,"INVALID_ACTIVITY_REPORT_INPUT");
        if(repository.claimed(id))throw new ActivityReportFailure(409,"REPORT_EDIT_LOCKED");
        if(now.after(policy.editableUntil(report.getCreatedAt())))throw new ActivityReportFailure(409,"REPORT_EDIT_CLOSED");
        long revision=repository.revisionCount(id)+1;
        if(input.expectedRevision!=revision)throw new ActivityReportFailure(409,"REPORT_REVISION_STALE");
        repository.insertRevision(new ActivityReportRevision(UUID.randomUUID().toString(),report,(int)revision,actor,now));
        report.change(input.activityFlag,input.inactiveReasonCode,now);repository.flush();return view(report);
    }
    public Map<String,Object> get(Authentication auth,String id) {
        String actor=actor(auth);identifier(id);consents.requireRequiredConsents(auth);
        MatchRequest request=source(id,actor,false);eligible(request,new Date());ActivityReport report=repository.find(id);
        if(report==null||!actor.equals(report.getReporterMemberId()))throw new ActivityReportFailure(404,"ACTIVITY_REPORT_NOT_FOUND");
        return view(report);
    }
    private MatchRequest source(String id,String actor,boolean lock) {
        MatchRequest request=repository.source(id,actor,lock);
        if(request==null)throw new ActivityReportFailure(404,"MATCH_REQUEST_NOT_FOUND");return request;
    }
    private void eligible(MatchRequest request,Date now) {
        if(!"CONFIRMED".equals(request.getStatus())||!request.isUserConfirmed()||!request.isCaregiverConfirmed()||!repository.hasConfirmedSchedule(request))
            throw new ActivityReportFailure(409,"MATCH_NOT_CONFIRMED");
        if(now.getTime()<request.getCareEndAt())throw new ActivityReportFailure(400,"CARE_SCHEDULE_NOT_ENDED");
    }
    private String actor(Authentication auth) {
        if(!access.hasRole(auth,"CAREGIVER"))throw new ActivityReportFailure(403,"ACCESS_DENIED");
        String actor=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(actor.length()>255)throw new ActivityReportFailure(400,"INVALID_MEMBER_ID");return actor;
    }
    private void identifier(String id) {
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new ActivityReportFailure(400,"INVALID_MATCH_IDENTIFIER");
    }
    private void validate(ActivityReportInput input) {
        if(input==null||!Arrays.asList("ACTIVE","INACTIVE").contains(input.activityFlag))throw new ActivityReportFailure(400,"INVALID_ACTIVITY_REPORT_INPUT");
        if("INACTIVE".equals(input.activityFlag)) {
            if(input.inactiveReasonCode==null||input.inactiveReasonCode.trim().isEmpty())throw new ActivityReportFailure(400,"INACTIVE_REASON_REQUIRED");
            if(!CANDIDATE_REASONS.contains(input.inactiveReasonCode))throw new ActivityReportFailure(400,"INVALID_INACTIVE_REASON");
        }else if(input.inactiveReasonCode!=null)throw new ActivityReportFailure(400,"INVALID_INACTIVE_REASON");
    }
    private Map<String,Object> view(ActivityReport report) {
        Map<String,Object> view=new LinkedHashMap<>();view.put("matchRequestId",report.getMatchRequestId());view.put("reporterMemberId",report.getReporterMemberId());
        view.put("activityFlag",report.getActivityFlag());view.put("inactiveReasonCode",report.getInactiveReasonCode());view.put("reportedAt",report.getReportedAt());
        view.put("createdAt",report.getCreatedAt());view.put("updatedAt",report.getUpdatedAt());view.put("reasonCodesFinal",false);
        Date until=policy.editableUntil(report.getCreatedAt());view.put("editableUntil",until);
        view.put("editable",!repository.claimed(report.getMatchRequestId())&&!new Date().after(until));view.put("revision",repository.revisionCount(report.getMatchRequestId())+1);return view;
    }
}
