package kr.gcare.service;

import java.time.Clock;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import kr.gcare.persistence.audit.AdminAuditLog;
import kr.gcare.persistence.child.ChildRepository;
import kr.gcare.persistence.match.*;
import kr.gcare.persistence.voucher.VoucherClaimRepository;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administrator view of all match requests: list, detail with event timeline and audit entries, and the administrator cancellation (ICARE-28).
 *
 * <p>개발 가정 (docs/matching-policy-draft.md, 관리자 정정 v0): the only correction is the cancellation of a REQUESTED, APPROVED or CONFIRMED request (ICARE-27:
 * a CONFIRMED one releases the caregiver's schedule and is refused while a voucher claim holds the usage); the reason is
 * required (at most {@value #REASON_MAX} characters) and stored encrypted in the audit entry.
 */
@Service @Transactional(readOnly=true)
public class AdminMatchRequestService {
    public static final int REASON_MAX=500;
    public static final String REASON_FIELD="matchAdminCancelReason";
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final String[] ROW_FIELDS={"matchRequestId","demandSnapshotId","memberId","caregiverId","status","careStartAt","careEndAt","createdAt","demandId","updatedAt","cancelCause","confirmDeadlineAt"};
    private final AdminMatchRequestRepository repository;private final AccessPolicy access;
    private final ChildRepository children;private final SensitiveFieldCipher cipher;private final ActionNotifier notifier;private final WorkNoteService notes;
    @org.springframework.beans.factory.annotation.Autowired private Clock clock;
    @org.springframework.beans.factory.annotation.Autowired private PostConfirmationCancelPolicy cancelPolicy;
    @org.springframework.beans.factory.annotation.Autowired private VoucherClaimRepository claims;
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
    public AdminMatchRequestService(AdminMatchRequestRepository repository,AccessPolicy access,ChildRepository children,SensitiveFieldCipher cipher,ActionNotifier notifier,WorkNoteService notes) {
        this.repository=repository;this.access=access;this.children=children;this.cipher=cipher;this.notifier=notifier;this.notes=notes;
    }
    public Map<String,Object> list(Authentication auth,String status,Long from,Long to,String q,String sort,boolean nameFilterPresent,int page,int size) {
        if(!access.hasRole(auth,"ADMIN"))throw new MatchRequestFailure(403,"ACCESS_DENIED");
        if(nameFilterPresent)throw new MatchRequestFailure(400,"INVALID_ADMIN_MATCH_FILTER");
        String[] order=sort.split(",",-1);
        if(page<0||page>1000000||size<1||size>100||!Arrays.asList("","REQUESTED","APPROVED","CONFIRMED","CANCELLED").contains(status)
            ||order.length!=2||!Arrays.asList("createdAt","updatedAt","careStartAt","careEndAt","status").contains(order[0])
            ||!Arrays.asList("asc","desc").contains(order[1])||invalidDate(from)||invalidDate(to)||from!=null&&to!=null&&from>=to||q==null||q.length()>64)
            throw new MatchRequestFailure(400,"INVALID_ADMIN_MATCH_SEARCH");
        String term=q.trim();
        String prefix=term.isEmpty()?null:term.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        Set<String> nameIds=prefix==null?Collections.<String>emptySet():labels.idsByName(term);
        List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:repository.list(status,from,to,prefix,nameIds,order[0],"desc".equals(order[1]),page,size)) {
            Map<String,Object> item=new LinkedHashMap<>();for(int i=0;i<ROW_FIELDS.length;i++)item.put(ROW_FIELDS[i],row[i]);items.add(item);
        }
        addNames(items);
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(status,from,to,prefix,nameIds));
        result.put("page",page);result.put("size",size);result.put("nameSearchAvailable",true);return result;
    }
    /** Adds memberName and caregiverName (null when unknown) with one directory lookup for the whole page. */
    private void addNames(List<Map<String,Object>> items) {
        Set<String> ids=new HashSet<>();
        for(Map<String,Object> item:items){ids.add((String)item.get("memberId"));ids.add((String)item.get("caregiverId"));}
        Map<String,String> names=labels.names(ids);
        for(Map<String,Object> item:items){item.put("memberName",names.get(item.get("memberId")));item.put("caregiverName",names.get(item.get("caregiverId")));}
    }
    private boolean invalidDate(Long value){return value!=null&&(value < -62135596800000L||value > 253402300799999L);}

    /** Request summary, event timeline (evidence reduced to its type) and administrator audit entries with the decrypted reason. */
    public Map<String,Object> detail(Authentication auth,String id) {
        administrator(auth);requireId(id);
        Object[] row=repository.row(id);if(row==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        Map<String,Object> request=new LinkedHashMap<>();for(int i=0;i<ROW_FIELDS.length;i++)request.put(ROW_FIELDS[i],row[i]);
        // Reason of a user's or caregiver's cancellation of a CONFIRMED match (ICARE-27); administrator reasons are in the audit entries.
        byte[] partyReason=repository.partyCancelReason(id);
        try{request.put("cancelReason",partyReason==null?null:cipher.decrypt(partyReason,id,(String)row[2],MatchRequestService.CANCEL_REASON_FIELD));}
        catch(RuntimeException failure){throw new MatchRequestFailure(503,"SENSITIVE_DATA_UNAVAILABLE");}
        addNames(Collections.singletonList(request));
        List<Map<String,Object>> events=new ArrayList<>();
        for(Object[] e:repository.events(id)) {
            Map<String,Object> item=new LinkedHashMap<>();item.put("eventId",e[0]);item.put("fromStatus",e[1]);item.put("toStatus",e[2]);item.put("actorMemberId",e[3]);item.put("actorRole",e[4]);
            item.put("evidenceType",evidenceType((String)e[5]));item.put("occurredAt",((Date)e[6]).getTime());events.add(item);
        }
        List<Map<String,Object>> audits=new ArrayList<>();
        for(AdminAuditLog a:repository.audits(id)) {
            Map<String,Object> item=new LinkedHashMap<>();item.put("auditId",a.getAuditId());item.put("adminMemberId",a.getAdminMemberId());item.put("action",a.getAction());
            item.put("beforeStatus",a.getBeforeStatus());item.put("afterStatus",a.getAfterStatus());item.put("occurredAt",a.getOccurredAt().getTime());
            byte[] packet=a.getReason();
            try{item.put("reason",packet==null?null:cipher.decrypt(packet,a.getAuditId(),id,REASON_FIELD));}
            catch(RuntimeException failure){throw new MatchRequestFailure(503,"SENSITIVE_DATA_UNAVAILABLE");}
            audits.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("request",request);result.put("events",events);result.put("audits",audits);return result;
    }
    /** Only the kind of evidence is shown: its own "type" when present, otherwise the two-sided confirmation evidence. No stored value is passed on. */
    private static String evidenceType(String evidence) {
        if(evidence==null)return null;
        try{JsonNode type=new ObjectMapper().readTree(evidence).get("type");return type!=null&&type.isTextual()&&type.asText().matches("[A-Z_]{1,64}")?type.asText():"CONFIRMATION_EVIDENCE";}
        catch(java.io.IOException|RuntimeException ignored){return "UNKNOWN";}
    }

    /**
     * Administrator cancellation of a REQUESTED or APPROVED request. Locks the original child rows and then the request (the same order as the user
     * cancellation), and in one transaction writes the new state with cancel cause ADMIN_CORRECTION, a MatchEvent (actor ADMIN), an AdminAuditLog entry
     * with the encrypted reason, notification events for both parties and an optional linked memo. Repeating the call on a request that an administrator
     * already cancelled answers {@code changed=false} and creates nothing.
     */
    @Transactional public Map<String,Object> cancel(Authentication auth,String id,AdminMatchRequestCancelInput input) {
        String admin=administrator(auth);requireId(id);
        String reason=input==null||input.reason==null?"":input.reason.trim();
        if(reason.isEmpty()||reason.length()>REASON_MAX)throw new MatchRequestFailure(400,"INVALID_MATCH_ADMIN_CANCEL");
        String expected=input.expectedStatus;
        if(expected!=null&&!Arrays.asList("REQUESTED","APPROVED","CONFIRMED","CANCELLED").contains(expected))throw new MatchRequestFailure(400,"INVALID_MATCH_ADMIN_CANCEL");
        if(!notes.validDraft(input.note))throw new MatchRequestFailure(400,"INVALID_MATCH_NOTE");
        Object[] parties=repository.parties(id);if(parties==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        String owner=(String)parties[0],caregiver=(String)parties[1];
        List<String> childIds=repository.childIds(id);
        if(childIds.isEmpty()||childIds.size()>100)throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        for(String childId:childIds)if(children.findOwned(childId,owner,true,true)==null)throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        MatchRequest request=repository.lock(id);if(request==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        Map<String,Object> result=new LinkedHashMap<>();
        if("CANCELLED".equals(request.getStatus())&&"ADMIN_CORRECTION".equals(request.getCancelCause())) {
            fill(result,request,false,Collections.<Map<String,Object>>emptyList());return result;
        }
        String before=request.getStatus();
        if(expected!=null&&!expected.equals(before))throw new MatchRequestFailure(409,"MATCH_STATE_CONFLICT");
        String denial=cancelPolicy.adminDenial("CONFIRMED".equals(before)&&claims.isClaimed(id));
        if(denial!=null)throw new MatchRequestFailure(409,denial);
        if(!request.adminCancelRequested(new Date(clock.millis())))throw new MatchRequestFailure(409,"MATCH_NOT_ADMIN_CANCELLABLE");
        // A cancelled CONFIRMED match no longer holds the caregiver's schedule; the history stays in the events and the audit entry.
        if("CONFIRMED".equals(before))repository.releaseConfirmedSchedule(id);
        MatchEvent event=repository.appendAdminCancellation(request,admin,before);
        AdminAuditLog log=AdminAuditLog.stateChange(admin,AdminMatchRequestRepository.AUDIT_TYPE,id,"ADMIN_CANCEL",repository.auditCount(id),before,"CANCELLED");
        log.protectReason(cipher.encrypt(reason,log.getAuditId(),id,REASON_FIELD));
        repository.audit(log);
        notes.appendLinked(admin,"ADMIN",WorkNoteSubjectType.MATCH_REQUEST,id,MatchRequestService.caseKey(id),"MATCH_ADMIN_CANCELLED",event.getEventId(),input.note);
        List<Map<String,Object>> previews=new ArrayList<>();
        Map<String,Object> toUser=notifier.match("MATCH_ADMIN_CANCELLED",":USER",owner,"USER",id,event.getEventId(),true);
        Map<String,Object> toCaregiver=notifier.match("MATCH_ADMIN_CANCELLED",":CAREGIVER",caregiver,"CAREGIVER",id,event.getEventId(),true);
        if(toUser!=null)previews.add(toUser);
        if(toCaregiver!=null)previews.add(toCaregiver);
        fill(result,request,true,previews);return result;
    }
    private static void fill(Map<String,Object> result,MatchRequest request,boolean changed,List<Map<String,Object>> previews) {
        result.put("matchRequestId",request.getMatchRequestId());result.put("status",request.getStatus());result.put("cancelCause",request.getCancelCause());
        result.put("changed",changed);result.put("updatedAt",request.getUpdatedAt().getTime());result.put("notificationPreviews",previews);
    }
    private String administrator(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN"))throw new MatchRequestFailure(403,"ACCESS_DENIED");
        return ((MemberPrincipal)auth.getPrincipal()).getMemberId();
    }
    private static void requireId(String id){if(id==null||!id.matches(UUID_PATTERN))throw new MatchRequestFailure(400,"INVALID_MATCH_IDENTIFIER");}
}
