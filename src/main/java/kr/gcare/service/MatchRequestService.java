package kr.gcare.service;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.dao.DataIntegrityViolationException;
import kr.gcare.persistence.child.ChildRepository;
import kr.gcare.persistence.match.*;
import kr.gcare.persistence.voucher.VoucherClaimRepository;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class MatchRequestService {
    private final MatchRequestRepository repository; private final ChildRepository children;
    private final AccessPolicy access; private final ConsentService consents;
    @PersistenceContext private EntityManager entityManager;
    @org.springframework.beans.factory.annotation.Autowired private CaregiverApprovalService approval;
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
    private final WorkNoteService notes; private final ActionNotifier notifier;
    public MatchRequestService(MatchRequestRepository repository,ChildRepository children,AccessPolicy access,ConsentService consents,WorkNoteService notes,ActionNotifier notifier) {
        this.repository=repository;this.children=children;this.access=access;this.consents=consents;this.notes=notes;this.notifier=notifier;
    }
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    @org.springframework.beans.factory.annotation.Autowired private SensitiveFieldCipher cipher;
    @org.springframework.beans.factory.annotation.Autowired private Clock clock;
    @org.springframework.beans.factory.annotation.Autowired private ConfirmationDeadlinePolicy deadlines;
    @org.springframework.beans.factory.annotation.Autowired private PostConfirmationCancelPolicy cancelPolicy;
    @org.springframework.beans.factory.annotation.Autowired private VoucherClaimRepository claims;
    /** Field name bound into the encrypted cancellation reason of a party (ICARE-27). */
    public static final String CANCEL_REASON_FIELD="matchConfirmedCancelReason";
    public static String caseKey(String matchRequestId){return "MATCH_REQUEST:"+matchRequestId;}
    private void checkNote(WorkNoteDraft note){if(!notes.validDraft(note))throw new MatchRequestFailure(400,"INVALID_MATCH_NOTE");}
    private void note(String author,String role,MatchEvent event,String stage,WorkNoteDraft draft) {
        String id=event.getRequest().getMatchRequestId();
        notes.appendLinked(author,role,WorkNoteSubjectType.MATCH_REQUEST,id,caseKey(id),stage,event.getEventId(),draft);
    }
    @SafeVarargs private static List<Map<String,Object>> previews(Map<String,Object>... preview) {
        List<Map<String,Object>> result=new ArrayList<>();for(Map<String,Object> p:preview)if(p!=null)result.add(p);return result;
    }
    /** True when the member is the owner (role USER) or the target caregiver (role CAREGIVER) of the request; used by the work-note page. */
    public boolean isParty(Authentication auth,String id,String role) {
        if(!access.hasRole(auth,role)||id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))return false;
        String member=((MemberPrincipal)auth.getPrincipal()).getMemberId();Object[] parties=repository.parties(id);
        return parties!=null&&member.equals(parties["USER".equals(role)?0:1]);
    }
    @Transactional public Map<String,Object> create(Authentication auth,MatchRequestInput input) {
        String owner=owner(auth);validate(input,owner);consents.requireRequiredConsents(auth);
        List<Object[]> source=repository.snapshot(input.demandSnapshotId,owner);
        if(source.isEmpty())throw new MatchRequestFailure(404,"DEMAND_SNAPSHOT_NOT_FOUND");
        requireEligibleCaregiver(input.caregiverId);
        long[] schedule=schedule((String)source.get(0)[1]);
        List<Object[]> copies=repository.childReferences(input.demandSnapshotId);
        if(copies.isEmpty()||copies.size()>100)throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        Map<String,Set<String>> active=new LinkedHashMap<>();
        // Lock stable original child rows in order, including archived rows, across all snapshots.
        for(Object[] copy:copies){String child=(String)copy[1];
            if(children.findOwned(child,owner,true,true)==null)throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
            active.put(child,new HashSet<>());}
        List<Object[]> counts=repository.counts(active.keySet(),schedule[0],schedule[1]);
        for(Object[] row:counts)if("CONFIRMED".equals(row[1]))throw new MatchRequestFailure(409,"MATCH_ALREADY_CONFIRMED");
        for(Object[] row:counts){String caregiver=(String)row[2];
            if(input.caregiverId.equals(caregiver))throw new MatchRequestFailure(409,"DUPLICATE_MATCH_REQUEST");
            active.get((String)row[0]).add(caregiver);}
        int maxCount=0;for(Set<String> caregivers:active.values())maxCount=Math.max(maxCount,caregivers.size());
        if(maxCount>=3)throw new MatchRequestFailure(409,"MATCH_LIMIT_REACHED");
        if(repository.hasConfirmedSchedule(input.caregiverId,schedule[0],schedule[1]))throw new MatchRequestFailure(409,"MATCH_SCHEDULE_CONFLICT");
        MatchEvent created=repository.insert(owner,(String)source.get(0)[2],input.demandSnapshotId,input.caregiverId,schedule[0],schedule[1],copies);
        MatchRequest request=created.getRequest();
        note(owner,"USER",created,"MATCH_REQUESTED",input.note);
        Map<String,Object> preview=notifier.match("MATCH_REQUESTED","",input.caregiverId,"CAREGIVER",request.getMatchRequestId(),created.getEventId(),true);
        Map<String,Object> result=view(new Object[]{request.getMatchRequestId(),input.demandSnapshotId,input.caregiverId,"REQUESTED",schedule[0],schedule[1],request.getCreatedAt(),source.get(0)[2],request.getCreatedAt(),null});
        result.put("activeCount",maxCount+1);result.put("remainingSlots",2-maxCount);result.put("notificationPreviews",previews(preview));return result;
    }
    @Transactional public Map<String,Object> cancel(Authentication auth,String id){return cancel(auth,id,null);}
    @Transactional public Map<String,Object> cancel(Authentication auth,String id,WorkNoteDraft note) {
        String owner=owner(auth);
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new MatchRequestFailure(400,"INVALID_MATCH_IDENTIFIER");
        checkNote(note);
        if(repository.ownedView(id,owner).isEmpty())throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        consents.requireRequiredConsents(auth);
        List<String> childIds=repository.requestChildIds(id,owner);
        if(childIds.isEmpty()||childIds.size()>100)throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        // Creation and cancellation acquire original child locks before the request lock.
        for(String childId:childIds)if(children.findOwned(childId,owner,true,true)==null)
            throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        MatchRequest request=repository.lockOwned(id,owner);
        if(request==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        if(!request.cancelRequested())throw new MatchRequestFailure(409,"MATCH_NOT_CANCELLABLE");
        note(owner,"USER",repository.appendCancellation(request,owner),"MATCH_CANCELLED",note);
        return withSlots(owner,repository.ownedView(id,owner)).get(0);
    }
    @Transactional public Map<String,Object> approve(Authentication auth,String id){return caregiverDecision(auth,id,true,null);}
    @Transactional public Map<String,Object> decline(Authentication auth,String id){return caregiverDecision(auth,id,false,null);}
    @Transactional public Map<String,Object> approve(Authentication auth,String id,WorkNoteDraft note){return caregiverDecision(auth,id,true,note);}
    @Transactional public Map<String,Object> decline(Authentication auth,String id,WorkNoteDraft note){return caregiverDecision(auth,id,false,note);}
    private Map<String,Object> caregiverDecision(Authentication auth,String id,boolean approve,WorkNoteDraft note) {
        String actor=member(auth,"CAREGIVER");
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new MatchRequestFailure(400,"INVALID_MATCH_IDENTIFIER");
        checkNote(note);
        List<Object[]> source=repository.caregiverView(id,actor);
        if(source.isEmpty())throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        consents.requireRequiredConsents(auth);Object[] row=source.get(0);String owner=(String)row[10];
        List<String> childIds=repository.requestChildIds(id,owner);
        if(childIds.isEmpty()||childIds.size()>100)throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        for(String childId:childIds)if(children.findOwned(childId,owner,true,true)==null)
            throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        MatchRequest request=repository.lockForCaregiver(id,actor);
        if(request==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        if(!"REQUESTED".equals(request.getStatus()))throw new MatchRequestFailure(409,approve?"MATCH_NOT_APPROVABLE":"MATCH_NOT_DECLINABLE");
        if(approve&&repository.hasConfirmedSchedule(actor,((Number)row[4]).longValue(),((Number)row[5]).longValue()))
            throw new MatchRequestFailure(409,"MATCH_SCHEDULE_CONFLICT");
        if(approve){Date now=new Date(clock.millis());request.approveRequested(now,Date.from(deadlines.deadline(now.toInstant(),Instant.ofEpochMilli(request.getCareStartAt()))));}else request.declineRequested();
        MatchEvent decided=repository.appendCaregiverDecision(request,actor);
        note(actor,"CAREGIVER",decided,approve?"MATCH_APPROVED":"MATCH_DECLINED",note);
        Map<String,Object> preview=notifier.match(approve?"MATCH_APPROVED":"MATCH_DECLINED","",owner,"USER",id,decided.getEventId(),true);
        Map<String,Object> result=withSlots(owner,repository.caregiverView(id,actor)).get(0);result.put("confirmDeadlineAt",request.getConfirmDeadlineAt());
        result.put("notificationPreviews",previews(preview));return result;
    }
    @Transactional public Map<String,Object> confirmUser(Authentication auth,String id){return confirm(auth,id,false,null);}
    @Transactional public Map<String,Object> confirmCaregiver(Authentication auth,String id){return confirm(auth,id,true,null);}
    @Transactional public Map<String,Object> confirmUser(Authentication auth,String id,WorkNoteDraft note){return confirm(auth,id,false,note);}
    @Transactional public Map<String,Object> confirmCaregiver(Authentication auth,String id,WorkNoteDraft note){return confirm(auth,id,true,note);}
    private Map<String,Object> confirm(Authentication auth,String id,boolean caregiverSide,WorkNoteDraft note) {
        String role=caregiverSide?"CAREGIVER":"USER",actor=member(auth,role);
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new MatchRequestFailure(400,"INVALID_MATCH_IDENTIFIER");
        checkNote(note);List<Map<String,Object>> previews=new ArrayList<>();
        List<Object[]> source=caregiverSide?repository.caregiverView(id,actor):repository.ownedView(id,actor);
        if(source.isEmpty())throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        consents.requireRequiredConsents(auth);String owner=caregiverSide?(String)source.get(0)[10]:actor;
        List<String> childIds=repository.requestChildIds(id,owner);
        if(childIds.isEmpty()||childIds.size()>100)throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        for(String childId:childIds)if(children.findOwned(childId,owner,true,true)==null)
            throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        // Overlapping requests of the same caregiver are locked in id order before the request lock.
        Object[] row=source.get(0);
        repository.lockCaregiverWindow((String)row[2],((Number)row[4]).longValue(),((Number)row[5]).longValue());
        MatchRequest request=caregiverSide?repository.lockForCaregiver(id,actor):repository.lockOwned(id,actor);
        if(request==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        String previous=request.getStatus();
        if(!Arrays.asList("REQUESTED","APPROVED","CONFIRMED").contains(previous)
                ||"CONFIRMED".equals(previous)&&!(request.isUserConfirmed()&&request.isCaregiverConfirmed()))
            throw new MatchRequestFailure(409,"MATCH_NOT_CONFIRMABLE");
        if(!(caregiverSide?request.isCaregiverConfirmed():request.isUserConfirmed())) {
            boolean completes=caregiverSide?request.isUserConfirmed():request.isCaregiverConfirmed();
            // Child locks taken above serialize final confirmations of the same child across caregivers.
            if(completes)for(Object[] count:repository.counts(childIds,request.getCareStartAt(),request.getCareEndAt()))
                if("CONFIRMED".equals(count[1]))throw new MatchRequestFailure(409,"MATCH_ALREADY_CONFIRMED");
            if(completes&&repository.hasConfirmedSchedule(request.getCaregiverId(),request.getCareStartAt(),request.getCareEndAt()))
                throw new MatchRequestFailure(409,"MATCH_SCHEDULE_CONFLICT");
            request.confirmEvidence(caregiverSide);
            if(completes)try{repository.claimConfirmedSchedule(request);}
                catch(DataIntegrityViolationException conflict){throw new MatchRequestFailure(409,"MATCH_SCHEDULE_CONFLICT");}
            Map<String,Object> evidence=confirmationEvidence(request);evidence.put("demandSnapshotId",source.get(0)[1]);
            String payload;try{payload=new ObjectMapper().writeValueAsString(evidence);}
            catch(JsonProcessingException failure){throw new MatchRequestFailure(503,"MATCH_EVIDENCE_UNAVAILABLE");}
            MatchEvent confirmedEvent=repository.appendConfirmation(request,actor,role,previous,payload);
            note(actor,role,confirmedEvent,"MATCH_CONFIRMED_"+role,note);
            // The counterpart is told about every confirmation; both sides are told when the final confirmation completes the match.
            String other=caregiverSide?owner:request.getCaregiverId();
            Map<String,Object> preview=notifier.match("MATCH_CONFIRMED","",other,caregiverSide?"USER":"CAREGIVER",id,confirmedEvent.getEventId(),true);
            if(preview!=null)previews.add(preview);
            if(completes)notifier.match("MATCH_CONFIRMED",":FINAL",actor,role,id,confirmedEvent.getEventId(),false);
        } else if(note!=null&&!notes.matchesLinked(WorkNoteSubjectType.MATCH_REQUEST,id,repository.confirmationEventId(id,actor),note)) {
            // A replayed confirmation may repeat its memo but must not change it.
            throw new MatchRequestFailure(409,"MATCH_NOTE_CONFLICT");
        }
        List<Object[]> rows=caregiverSide?repository.caregiverView(id,actor):repository.ownedView(id,actor);
        Map<String,Object> result=withSlots(owner,rows).get(0);result.putAll(confirmationEvidence(request));result.put("confirmDeadlineAt",request.getConfirmDeadlineAt());
        boolean granted=caregiverSide&&sensitiveAccessGranted(request,actor);
        result.put("sensitiveAccessAvailable",granted);result.put("sensitiveGrantedAt",granted?request.getConfirmedAt():null);result.put("notificationPreviews",previews);return result;
    }
    @Transactional public Map<String,Object> confirmedCancelUser(Authentication auth,String id,ConfirmedCancelInput input){return confirmedCancel(auth,id,input,false);}
    @Transactional public Map<String,Object> confirmedCancelCaregiver(Authentication auth,String id,ConfirmedCancelInput input){return confirmedCancel(auth,id,input,true);}
    /**
     * Cancellation of a CONFIRMED match by its user or caregiver (ICARE-27, docs/matching-policy-draft.md). Only the request row is locked: the change releases
     * capacity and takes no new claim, so no child or window lock is needed. In one transaction: status CANCELLED with cause USER_/CAREGIVER_CONFIRMED_CANCEL
     * and the encrypted reason, release of the caregiver's schedule claim, a MatchEvent (CONFIRMED to CANCELLED), the optional memo and a notification to the
     * counterpart. Sensitive-information access ends with the state change itself (see {@link #sensitiveAccessGranted}).
     */
    private Map<String,Object> confirmedCancel(Authentication auth,String id,ConfirmedCancelInput input,boolean caregiverSide) {
        String role=caregiverSide?"CAREGIVER":"USER",actor=member(auth,role);
        if(id==null||!id.matches(UUID_PATTERN))throw new MatchRequestFailure(400,"INVALID_MATCH_IDENTIFIER");
        String reason=input==null||input.reason==null?"":input.reason.trim();
        if(reason.isEmpty()||reason.length()>ConfirmedCancelInput.REASON_MAX)throw new MatchRequestFailure(400,"INVALID_MATCH_CANCEL");
        checkNote(input.note);
        List<Object[]> source=caregiverSide?repository.caregiverView(id,actor):repository.ownedView(id,actor);
        if(source.isEmpty())throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        consents.requireRequiredConsents(auth);String owner=caregiverSide?(String)source.get(0)[10]:actor;
        MatchRequest request=caregiverSide?repository.lockForCaregiver(id,actor):repository.lockOwned(id,actor);
        if(request==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        if(!"CONFIRMED".equals(request.getStatus()))throw new MatchRequestFailure(409,"MATCH_NOT_CONFIRMED_CANCELLABLE");
        String denial=cancelPolicy.partyDenial(request.getCareStartAt(),clock.millis(),claims.isClaimed(id));
        if(denial!=null)throw new MatchRequestFailure(409,denial);
        request.confirmedCancelRequested(caregiverSide?"CAREGIVER_CONFIRMED_CANCEL":"USER_CONFIRMED_CANCEL",cipher.encrypt(reason,id,owner,CANCEL_REASON_FIELD),new Date(clock.millis()));
        repository.releaseConfirmedSchedule(id);
        MatchEvent event=repository.appendTransition(request,actor,role,"CONFIRMED");
        note(actor,role,event,"MATCH_CONFIRMED_CANCELLED",input.note);
        Map<String,Object> preview=notifier.match("MATCH_CONFIRMED_CANCELLED","",caregiverSide?owner:request.getCaregiverId(),caregiverSide?"USER":"CAREGIVER",id,event.getEventId(),true);
        Map<String,Object> result=withSlots(owner,caregiverSide?repository.caregiverView(id,actor):repository.ownedView(id,actor)).get(0);
        result.put("notificationPreviews",previews(preview));return result;
    }
    /** Boolean gate kept for compatibility; it returns no data, so it writes no access audit record. */
    @Transactional public Map<String,Object> sensitiveAccess(Authentication auth,String id) {
        String actor=member(auth,"CAREGIVER");consents.requireRequiredConsents(auth);
        if(id==null||!id.matches(UUID_PATTERN))throw new MatchRequestFailure(400,"INVALID_MATCH_IDENTIFIER");
        // The same false response for missing and unassigned requests prevents existence disclosure.
        MatchRequest request=repository.lockForCaregiver(id,actor);
        return Collections.singletonMap("sensitiveAccessAvailable",request!=null&&sensitiveAccessGranted(request,actor));
    }
    /**
     * Returns the detailed address and child sensitive fields frozen in the request's snapshots to the final confirmed caregiver.
     * Every other caller, state or identifier gets the same 404. An access record is appended only when data is actually returned;
     * a failed decryption or audit write returns nothing. Decrypted values are never logged or stored in the audit record.
     */
    @Transactional public Map<String,Object> sensitiveDetails(Authentication auth,String id) {
        String actor=member(auth,"CAREGIVER");consents.requireRequiredConsents(auth);
        MatchRequest request=id!=null&&id.matches(UUID_PATTERN)?repository.lockForCaregiver(id,actor):null;
        if(request==null||!sensitiveAccessGranted(request,actor))throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        Object[] source=repository.sensitiveSource(id);
        if(source==null)throw new MatchRequestFailure(404,"MATCH_REQUEST_NOT_FOUND");
        Map<String,Object> result=new LinkedHashMap<>();result.put("matchRequestId",id);result.put("sensitiveGrantedAt",request.getConfirmedAt());
        try {
            result.put("addressDetail",source[2]==null?null:cipher.decrypt((byte[])source[2],(String)source[0],(String)source[1],"addressDetail"));
            ObjectMapper mapper=new ObjectMapper();List<Map<String,Object>> children=new ArrayList<>();
            for(Object[] row:repository.sensitiveChildren(id)) {
                JsonNode values=mapper.readTree((String)row[1]);Map<String,Object> child=new LinkedHashMap<>();
                child.put("relation",text(values.get("relation")));child.put("birthYearMonth",text(values.get("birthYearMonth")));
                for(String field:Arrays.asList("allergy","medication","disabilityDisease","notes")) {
                    JsonNode packet=values.get(field+"Enc");
                    child.put(field,packet==null||packet.isNull()?null:cipher.decrypt(packet.binaryValue(),(String)row[0],(String)source[1],field));
                }
                children.add(child);
            }
            result.put("children",children);
        } catch(java.io.IOException|RuntimeException failure) {
            // Fixed code only: decrypted values, ciphertext and cause text are not carried into the error.
            throw new MatchRequestFailure(503,"SENSITIVE_DATA_UNAVAILABLE");
        }
        Date viewedAt=new Date();Map<String,Object> evidence=new LinkedHashMap<>();
        evidence.put("type","SENSITIVE_DETAILS_VIEWED");evidence.put("matchRequestId",id);evidence.put("viewedAt",viewedAt.getTime());
        String payload;try{payload=new ObjectMapper().writeValueAsString(evidence);}
        catch(JsonProcessingException failure){throw new MatchRequestFailure(503,"MATCH_EVIDENCE_UNAVAILABLE");}
        entityManager.persist(new MatchEvent(request,actor,"CAREGIVER",request.getStatus(),request.getStatus(),viewedAt,payload));
        entityManager.flush();return result;
    }
    private static String text(JsonNode node){return node==null||node.isNull()?null:node.asText();}
    /**
     * The single predicate for sensitive-information access. Only a final confirmed match with both confirmations and the assigned
     * caregiver qualifies, so any later state (cancelled, completed) revokes access automatically. Consent withdrawal is not modelled (policy pending).
     */
    private boolean sensitiveAccessGranted(MatchRequest request,String actor) {
        return "CONFIRMED".equals(request.getStatus())&&actor.equals(request.getCaregiverId())
            &&request.isUserConfirmed()&&request.isCaregiverConfirmed()&&request.getConfirmedAt()!=null;
    }
    private Map<String,Object> confirmationEvidence(MatchRequest request) {
        Map<String,Object> evidence=new LinkedHashMap<>();evidence.put("userConfirmed",request.isUserConfirmed());
        evidence.put("caregiverConfirmed",request.isCaregiverConfirmed());evidence.put("userConfirmedAt",request.getUserConfirmedAt());
        evidence.put("caregiverConfirmedAt",request.getCaregiverConfirmedAt());evidence.put("confirmedAt",request.getConfirmedAt());return evidence;
    }
    /** Own list: {@code status} (any of REQUESTED/APPROVED/CONFIRMED/CANCELLED, repeated or comma-separated), care period overlap with [from,to) in epoch ms, {@code q} on caregiver/request id, {@code sort}. */
    public Map<String,Object> list(Authentication auth,int page,int size){return list(auth,page,size,null,null,null,null,null);}
    public Map<String,Object> list(Authentication auth,int page,int size,List<String> status,Long from,Long to,String q,String sort) {
        String owner=owner(auth);consents.requireRequiredConsents(auth);
        if(page<0||page>1000000||size<1||size>100)throw new MatchRequestFailure(400,"INVALID_MATCH_PAGE");
        MatchRequestFilter filter=filter(status,from,to,q,sort);
        List<Object[]> rows=repository.list(owner,filter,page,size);
        List<Map<String,Object>> items=withRegistration(withSlots(owner,rows),false);withLabels(items,rows,page*size,false);
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.count(owner,filter));result.put("page",page);result.put("size",size);return result;
    }
    public Map<String,Object> caregiverList(Authentication auth,int page,int size){return caregiverList(auth,page,size,null,null,null,null,null);}
    public Map<String,Object> caregiverList(Authentication auth,int page,int size,List<String> status,Long from,Long to,String q,String sort) {
        String actor=member(auth,"CAREGIVER");consents.requireRequiredConsents(auth);
        if(page<0||page>1000000||size<1||size>100)throw new MatchRequestFailure(400,"INVALID_MATCH_PAGE");
        MatchRequestFilter filter=filter(status,from,to,q,sort);
        List<Object[]> rows=repository.listForCaregiver(actor,filter,page,size);
        List<Map<String,Object>> items=withRegistration(withSlots(actor,rows,true),true);withLabels(items,rows,page*size,true);
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",repository.countForCaregiver(actor,filter));result.put("page",page);result.put("size",size);return result;
    }
    /** Adds the masked label of the other party (caregiver for users, user for caregivers); raw member IDs are not a label. */
    private void withLabels(List<Map<String,Object>> items,List<Object[]> rows,int offset,boolean caregiver) {
        List<String> ids=new ArrayList<>();
        for(Object[] row:rows)ids.add((String)row[caregiver?13:2]);
        Map<String,String> names=labels.names(ids);
        for(int i=0;i<items.size();i++)items.get(i).put("displayLabel",MemberLabels.label(names.get(ids.get(i)),caregiver?"이용자":"돌보미",offset+i+1));
    }
    private MatchRequestFilter filter(List<String> status,Long from,Long to,String q,String sort) {
        Set<String> statuses=new LinkedHashSet<>();
        if(status!=null)for(String value:status)for(String part:value.split(",",-1)) {
            if(!MatchRequestFilter.STATUSES.contains(part))throw new MatchRequestFailure(400,"INVALID_MATCH_FILTER");
            statuses.add(part);
        }
        long max=253402300799999L;
        if(from!=null&&(from<0||from>max)||to!=null&&(to<0||to>max)||from!=null&&to!=null&&to<=from)throw new MatchRequestFailure(400,"INVALID_MATCH_FILTER");
        String query=q==null||q.isEmpty()?null:q;
        if(query!=null&&!query.matches("[A-Za-z0-9._@:-]{1,100}"))throw new MatchRequestFailure(400,"INVALID_MATCH_FILTER");
        String field="createdAt";boolean descending=true;
        if(sort!=null&&!sort.isEmpty()) {
            if(!sort.matches("(createdAt|careStartAt),(asc|desc)"))throw new MatchRequestFailure(400,"INVALID_MATCH_FILTER");
            field=sort.substring(0,sort.indexOf(','));descending=sort.endsWith("desc");
        }
        return new MatchRequestFilter(statuses,from,to,query,field,descending);
    }
    /** Adds, to list rows only, whether this side already registered its own activity report (caregiver) or satisfaction review (user); drives the list action label. */
    private List<Map<String,Object>> withRegistration(List<Map<String,Object>> items,boolean caregiver) {
        List<String> ids=new ArrayList<>();
        for(Map<String,Object> item:items)ids.add((String)item.get("matchRequestId"));
        Set<String> registered=ids.isEmpty()?Collections.<String>emptySet():new HashSet<>(entityManager.createQuery(caregiver
            ?"select a.matchRequestId from ActivityReport a where a.matchRequestId in :ids":"select r.matchRequestId from SatisfactionReview r where r.matchRequestId in :ids",String.class)
            .setParameter("ids",ids).getResultList());
        for(Map<String,Object> item:items)item.put(caregiver?"reportRegistered":"reviewRegistered",registered.contains(item.get("matchRequestId")));
        return items;
    }
    private List<Map<String,Object>> withSlots(String owner,List<Object[]> rows){return withSlots(owner,rows,false);}
    private List<Map<String,Object>> withSlots(String member,List<Object[]> rows,boolean caregiver) {
        List<String> ids=new ArrayList<>();
        for(Object[] row:rows)ids.add((String)row[0]);
        Map<String,Map<String,Set<String>>> targets=new HashMap<>();Set<String> confirmed=new HashSet<>();
        List<Object[]> slotTargets=caregiver?repository.caregiverSlotTargets(member,ids):repository.listSlotTargets(member,ids);
        for(Object[] target:slotTargets) {
            String id=(String)target[0];
            if("CONFIRMED".equals(target[2])){confirmed.add(id);continue;}
            targets.computeIfAbsent(id,key->new HashMap<>()).computeIfAbsent((String)target[1],key->new HashSet<>()).add((String)target[3]);
        }
        List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:rows) {
            String id=(String)row[0];int activeCount=0;
            for(Set<String> caregivers:targets.getOrDefault(id,Collections.emptyMap()).values())activeCount=Math.max(activeCount,caregivers.size());
            Map<String,Object> item=view(row);item.put("activeCount",activeCount);
            item.put("remainingSlots",confirmed.contains(id)?0:Math.max(0,3-activeCount));items.add(item);
        }
        return items;
    }
    private Map<String,Object> view(Object[] row){Map<String,Object> view=new LinkedHashMap<>();
        String[] fields={"matchRequestId","demandSnapshotId","caregiverId","status","careStartAt","careEndAt","createdAt","demandId","updatedAt","cancelCause"};
        for(int i=0;i<fields.length;i++)view.put(fields[i],row[i]);
        // List rows additionally carry each side's confirmation flag (no timestamps or evidence).
        // and the confirmation deadline (null until the caregiver approves).
        if(row.length>=13){view.put("userConfirmed",row[10]);view.put("caregiverConfirmed",row[11]);view.put("confirmDeadlineAt",row[12]);}view.put("max",3);return view;}
    private String owner(Authentication auth){return member(auth,"USER");}
    private String member(Authentication auth,String role) {
        if(!access.hasRole(auth,role))throw new MatchRequestFailure(403,"ACCESS_DENIED");
        String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();
        if(owner.length()>255)throw new MatchRequestFailure(400,"INVALID_MEMBER_ID");return owner;
    }
    private void validate(MatchRequestInput input,String owner) {
        if(input==null||input.demandSnapshotId==null||!input.demandSnapshotId.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new MatchRequestFailure(400,"INVALID_MATCH_IDENTIFIER");
        if(input.caregiverId==null||!input.caregiverId.matches("[A-Za-z0-9][A-Za-z0-9._@:-]{0,254}")||owner.equals(input.caregiverId))
            throw new MatchRequestFailure(400,"INVALID_MATCH_CAREGIVER");
        checkNote(input.note);
    }
    /** Uses the shared approval rule (CaregiverApprovalService); one code avoids existence disclosure. */
    private void requireEligibleCaregiver(String caregiver) {
        if(!approval.isCurrentlyApproved(caregiver))throw new MatchRequestFailure(409,"MATCH_CAREGIVER_NOT_ELIGIBLE");
    }
    private long[] schedule(String payload) {
        try{JsonNode node=new ObjectMapper().readTree(payload);JsonNode start=node.get("careStartAt"),end=node.get("careEndAt");
            if(start==null||end==null||!start.isIntegralNumber()||!end.isIntegralNumber()||!start.canConvertToLong()||!end.canConvertToLong()
                ||start.longValue() < -62135596800000L||end.longValue() > 253402300799999L||end.longValue()<=start.longValue())throw new IllegalArgumentException();return new long[]{start.longValue(),end.longValue()};
        }catch(java.io.IOException|RuntimeException failure){throw new MatchRequestFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");}
    }
}
