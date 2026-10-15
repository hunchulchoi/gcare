package kr.gcare.service;

import java.util.*;
import java.nio.charset.StandardCharsets;
import kr.gcare.persistence.calendar.*;
import kr.gcare.persistence.audit.AdminAuditLog;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class CalendarSlotService {
    private final CalendarSlotRepository repository;private final AccessPolicy access;private final ConsentService consents;private final SensitiveFieldCipher cipher;
    public CalendarSlotService(CalendarSlotRepository repository,AccessPolicy access,ConsentService consents,SensitiveFieldCipher cipher){this.repository=repository;this.access=access;this.consents=consents;this.cipher=cipher;}
    public static final class Saved {public final Map<String,Object> value;public final boolean created;private Saved(Map<String,Object> value,boolean created){this.value=value;this.created=created;}}
    private String owner(Authentication auth){if(!access.hasRole(auth,"CAREGIVER"))throw new CalendarSlotFailure(403,"ACCESS_DENIED");return ((MemberPrincipal)auth.getPrincipal()).getMemberId();}
    private void uuid(String id){if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_IDENTIFIER");}
    private void instant(Long value){if(value==null||value < -62135596800000L||value > 253402300799999L)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_TIME");}
    private CalendarSlot owned(Authentication auth,String id,boolean lock){String member=owner(auth);uuid(id);CalendarSlot slot=repository.find(id,member,lock);if(slot==null)throw new CalendarSlotFailure(404,"CALENDAR_SLOT_NOT_FOUND");consents.requireRequiredConsents(auth);return slot;}
    private void input(CalendarSlotInput i){
        if(i==null||i.expectedRevision==null||i.expectedRevision < -1||!Arrays.asList("AVAILABLE","BLOCKED").contains(i.kind))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_INPUT");instant(i.startAt);instant(i.endAt);
        if(i.startAt>=i.endAt)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_TIME");
        if(i.reason!=null){if(!i.kind.equals("BLOCKED")||i.reason.trim().isEmpty()||i.reason.length()>4000||!StandardCharsets.UTF_8.newEncoder().canEncode(i.reason))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REASON");for(int n=0;n<i.reason.length();n++){char c=i.reason.charAt(n);if(Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t')throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REASON");}}
    }
    private String reason(CalendarSlot s){return cipher.decrypt(s.getReason(),s.getSlotId(),s.getMemberId(),"calendarReason");}
    private Map<String,Object> view(CalendarSlot s){Map<String,Object> v=new LinkedHashMap<>();v.put("slotId",s.getSlotId());v.put("kind",s.getKind());v.put("startAt",s.getStartAt());v.put("endAt",s.getEndAt());v.put("status",s.getStatus());v.put("revision",s.getRevision());v.put("updatedAt",s.getUpdatedAt());v.put("source",s.getSource());v.put("effectiveForMatching",s.getStatus().equals("STORED"));return v;}
    public Map<String,Object> detail(Authentication auth,String id){CalendarSlot s=owned(auth,id,false);Map<String,Object> v=view(s);v.put("reason",reason(s));return v;}
    private CalendarSlotSnapshot snapshot(CalendarSlot s,String action,String reason){CalendarSlotSnapshot h=new CalendarSlotSnapshot(s,action);h.protectReason(cipher.encrypt(reason,h.getSnapshotId(),s.getMemberId(),"calendarSnapshotReason"));repository.snapshot(h);repository.flush();return h;}
    @Transactional public Saved save(Authentication auth,String id,CalendarSlotInput i){
        String member=owner(auth);uuid(id);input(i);consents.requireRequiredConsents(auth);CalendarSlot s=repository.find(id,member,true);boolean created=s==null;
        if(created){if(i.expectedRevision!=-1)throw new CalendarSlotFailure(409,"CALENDAR_REVISION_CONFLICT");s=new CalendarSlot(id,member);s.replace(i.kind,i.startAt,i.endAt,cipher.encrypt(i.reason,id,member,"calendarReason"));repository.insert(s);}
        else {
            if(s.getStatus().equals("ARCHIVED"))throw new CalendarSlotFailure(409,"CALENDAR_SLOT_ARCHIVED");long revision=s.getRevision();
            boolean same=s.getKind().equals(i.kind)&&s.getStartAt()==i.startAt&&s.getEndAt()==i.endAt&&Objects.equals(reason(s),i.reason);
            if(same&&(i.expectedRevision==revision||i.expectedRevision==revision-1)){Map<String,Object> v=view(s);v.put("reason",i.reason);return new Saved(v,false);}
            if(i.expectedRevision!=revision)throw new CalendarSlotFailure(409,"CALENDAR_REVISION_CONFLICT");
            s.replace(i.kind,i.startAt,i.endAt,cipher.encrypt(i.reason,id,member,"calendarReason"));
        }
        s.changedBy("CAREGIVER");repository.flush();snapshot(s,created?"CREATED":"UPDATED",i.reason);Map<String,Object> v=view(s);v.put("reason",i.reason);return new Saved(v,created);
    }
    @Transactional public void archive(Authentication auth,String id,long revision){
        CalendarSlot s=owned(auth,id,true);if(revision<0)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REVISION");long actual=s.getRevision();
        if(s.getStatus().equals("ARCHIVED")&&(revision==actual||revision==actual-1))return;
        if(s.getStatus().equals("ARCHIVED")||revision!=actual)throw new CalendarSlotFailure(412,"CALENDAR_REVISION_CONFLICT");
        String reason=reason(s);s.changedBy("CAREGIVER");s.archive();repository.flush();snapshot(s,"ARCHIVED",reason);
    }
    private void page(int page,int size){if(page<0||page>100000||size<1||size>100)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_PAGE");}
    public Map<String,Object> list(Authentication auth,String search,Long from,Long to,String kind,String status,String sort,int page,int size){
        String member=owner(auth);consents.requireRequiredConsents(auth);String[] order=validateList(search,from,to,kind,status,sort,page,size,false);
        List<Map<String,Object>> items=new ArrayList<>();for(CalendarSlot s:repository.list(member,search,from,to,kind,status,order[0],order[1].equals("desc"),page,size))items.add(view(s));return pageView(items,repository.count(member,search,from,to,kind,status),page,size);
    }
    private String[] validateList(String search,Long from,Long to,String kind,String status,String sort,int page,int size,boolean admin){
        if(search==null||!search.matches("[0-9a-f-]{0,36}"))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_SEARCH");page(page,size);if(from!=null)instant(from);if(to!=null)instant(to);if(from!=null&&to!=null&&from>=to)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_WINDOW");
        if(!Arrays.asList("","AVAILABLE","BLOCKED").contains(kind)||!Arrays.asList("STORED","ARCHIVED","ALL").contains(status))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_FILTER");
        String[] order=sort.split(",",-1);if(order.length!=2||!(Arrays.asList("startAt","endAt","kind","updatedAt").contains(order[0])||(admin&&order[0].equals("memberId")))||!Arrays.asList("asc","desc").contains(order[1]))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_SORT");
        return order;
    }
    private void administrator(Authentication auth){if(!access.hasRole(auth,"ADMIN"))throw new CalendarSlotFailure(403,"ACCESS_DENIED");}
    public Map<String,Object> adminList(Authentication auth,String memberId,String search,Long from,Long to,String kind,String status,String sort,int page,int size){
        administrator(auth);
        String member=memberFilter(memberId);
        String[] order=validateList(search,from,to,kind,status,sort,page,size,true);
        List<Map<String,Object>> items=new ArrayList<>();for(Object[] row:repository.adminList(member,search,from,to,kind,status,order[0],order[1].equals("desc"),page,size))items.add(adminView(row));
        return pageView(items,repository.adminCount(member,search,from,to,kind,status),page,size);
    }
    private String memberFilter(String memberId){
        if(memberId==null||memberId.length()>255||!memberId.equals(memberId.trim())||!StandardCharsets.UTF_8.newEncoder().canEncode(memberId))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_MEMBER_FILTER");
        for(int n=0;n<memberId.length();n++)if(Character.isISOControl(memberId.charAt(n)))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_MEMBER_FILTER");
        return memberId.isEmpty()?null:memberId;
    }
    public Map<String,Object> counts(Authentication auth,long[] boundaries,String search,String kind,String status){
        String member=owner(auth);consents.requireRequiredConsents(auth);return periodCounts(false,member,boundaries,search,kind,status);
    }
    public Map<String,Object> adminCounts(Authentication auth,String memberId,long[] boundaries,String search,String kind,String status){
        administrator(auth);return periodCounts(true,memberFilter(memberId),boundaries,search,kind,status);
    }
    private long count(boolean admin,String member,String search,long from,long to,String kind,String status){return admin?repository.adminCount(member,search,from,to,kind,status):repository.count(member,search,from,to,kind,status);}
    private Map<String,Object> periodCounts(boolean admin,String member,long[] boundaries,String search,String kind,String status){
        if(boundaries==null||boundaries.length<2||boundaries.length>32)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_BOUNDARIES");
        for(int index=0;index<boundaries.length;index++){instant(boundaries[index]);if(index>0&&boundaries[index]<=boundaries[index-1])throw new CalendarSlotFailure(400,"INVALID_CALENDAR_BOUNDARIES");}
        validateList(search,boundaries[0],boundaries[boundaries.length-1],kind,status,"startAt,asc",0,1,admin);
        List<Map<String,Object>> periods=new ArrayList<>();
        for(int index=1;index<boundaries.length;index++){
            long from=boundaries[index-1],to=boundaries[index];Map<String,Object> period=new LinkedHashMap<>();period.put("fromAt",from);period.put("toAt",to);
            period.put("available",kind.isEmpty()||kind.equals("AVAILABLE")?count(admin,member,search,from,to,"AVAILABLE",status):0L);
            period.put("blocked",kind.isEmpty()||kind.equals("BLOCKED")?count(admin,member,search,from,to,"BLOCKED",status):0L);
            period.put("archived",status.equals("STORED")?0L:count(admin,member,search,from,to,kind,"ARCHIVED"));periods.add(period);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("periods",periods);result.put("total",count(admin,member,search,boundaries[0],boundaries[boundaries.length-1],kind,status));return result;
    }
    public Map<String,Object> adminDetail(Authentication auth,String id){administrator(auth);uuid(id);Object[] row=repository.adminDetail(id);if(row==null)throw new CalendarSlotFailure(404,"CALENDAR_SLOT_NOT_FOUND");return adminView(row);}
    private Map<String,Object> adminView(Object[] row){Map<String,Object> value=new LinkedHashMap<>();String[] keys={"slotId","memberId","kind","startAt","endAt","revision","updatedAt"};for(int index=0;index<keys.length;index++)value.put(keys[index],row[index]);value.put("status",row[7]==null?"STORED":"ARCHIVED");value.put("source",row[8]==null?"CAREGIVER":row[8]);value.put("effectiveForMatching",row[7]==null);return value;}
    public Map<String,Object> history(Authentication auth,String id,int page,int size){owned(auth,id,false);page(page,size);List<Map<String,Object>> items=new ArrayList<>();for(CalendarSlotSnapshot h:repository.history(id,page,size))items.add(historyView(h));return pageView(items,repository.historyCount(id),page,size);}
    private Map<String,Object> pageView(List<Map<String,Object>> items,long total,int page,int size){Map<String,Object> v=new LinkedHashMap<>();v.put("items",items);v.put("total",total);v.put("page",page);v.put("size",size);return v;}
    private Map<String,Object> historyView(CalendarSlotSnapshot h){Map<String,Object> v=new LinkedHashMap<>();v.put("snapshotId",h.getSnapshotId());v.put("slotId",h.getSlotId());v.put("sourceRevision",h.getSourceRevision());v.put("kind",h.getKind());v.put("startAt",h.getStartAt());v.put("endAt",h.getEndAt());v.put("status",h.getStatus());v.put("action",h.getAction());v.put("occurredAt",h.getOccurredAt());v.put("source",h.getSource());v.put("effectiveForMatching",false);return v;}
    public Map<String,Object> historyDetail(Authentication auth,String id,String snapshot){CalendarSlot s=owned(auth,id,false);uuid(snapshot);CalendarSlotSnapshot h=repository.snapshot(id,snapshot);if(h==null)throw new CalendarSlotFailure(404,"CALENDAR_SNAPSHOT_NOT_FOUND");Map<String,Object> v=historyView(h);v.put("reason",cipher.decrypt(h.getReason(),h.getSnapshotId(),s.getMemberId(),"calendarSnapshotReason"));return v;}
    private String adminActor(Authentication auth){administrator(auth);String actor=((MemberPrincipal)auth.getPrincipal()).getMemberId();memberFilter(actor);return actor;}
    private void changeReason(String value){
        if(value==null||value.trim().isEmpty()||!value.equals(value.trim())||value.length()>4000||!StandardCharsets.UTF_8.newEncoder().canEncode(value))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_CHANGE_REASON");
        for(int index=0;index<value.length();index++){char c=value.charAt(index);if(Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t')throw new CalendarSlotFailure(400,"INVALID_CALENDAR_CHANGE_REASON");}
    }
    private CalendarSlot adminBlocked(String id){uuid(id);CalendarSlot slot=repository.adminFind(id);if(slot==null)throw new CalendarSlotFailure(404,"CALENDAR_SLOT_NOT_FOUND");if(!slot.getKind().equals("BLOCKED"))throw new CalendarSlotFailure(409,"ADMIN_BLOCKED_SLOT_REQUIRED");return slot;}
    private String auditReason(AdminAuditLog audit){return cipher.decrypt(audit.getReason(),audit.getAuditId(),audit.getAfterSnapshot().getMemberId(),"calendarAdminChangeReason");}
    private boolean replay(CalendarSlot slot,long revision,String actor,String action,String reason){
        long actual=slot.getRevision();if(revision!=actual&&revision!=actual-1)return false;
        AdminAuditLog audit=repository.auditRevision(slot.getSlotId(),actual);
        return audit!=null&&audit.getAction().equals(action)&&audit.getAdminMemberId().equals(actor)&&Objects.equals(auditReason(audit),reason);
    }
    private void audit(CalendarSlot slot,String actor,String action,long beforeRevision,long beforeStart,long beforeEnd,String beforeStatus,String changeReason){
        CalendarSlotSnapshot after=snapshot(slot,action,reason(slot));
        AdminAuditLog audit=new AdminAuditLog(actor,action,beforeRevision,beforeStart,beforeEnd,beforeStatus,after);
        audit.protectReason(cipher.encrypt(changeReason,audit.getAuditId(),slot.getMemberId(),"calendarAdminChangeReason"));repository.audit(audit);repository.flush();
    }
    private Map<String,Object> adminView(CalendarSlot slot){Map<String,Object> value=view(slot);value.put("memberId",slot.getMemberId());return value;}
    @Transactional public Map<String,Object> adminCorrect(Authentication auth,String id,AdminCalendarCorrectionInput input){
        String actor=adminActor(auth);if(input==null||input.expectedRevision==null||input.expectedRevision<0)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REVISION");
        instant(input.startAt);instant(input.endAt);if(input.startAt>=input.endAt)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_TIME");changeReason(input.changeReason);
        CalendarSlot slot=adminBlocked(id);if(slot.getStatus().equals("ARCHIVED"))throw new CalendarSlotFailure(409,"CALENDAR_SLOT_ARCHIVED");
        if(slot.getStartAt()==input.startAt&&slot.getEndAt()==input.endAt&&replay(slot,input.expectedRevision,actor,"UPDATED",input.changeReason))return adminView(slot);
        long revision=slot.getRevision();if(input.expectedRevision!=revision)throw new CalendarSlotFailure(409,"CALENDAR_REVISION_CONFLICT");
        long beforeStart=slot.getStartAt(),beforeEnd=slot.getEndAt();String beforeStatus=slot.getStatus();
        slot.correctTimes(input.startAt,input.endAt);repository.flush();audit(slot,actor,"UPDATED",revision,beforeStart,beforeEnd,beforeStatus,input.changeReason);return adminView(slot);
    }
    @Transactional public void adminArchive(Authentication auth,String id,long revision,AdminCalendarArchiveInput input){
        String actor=adminActor(auth);if(revision<0||input==null)throw new CalendarSlotFailure(400,"INVALID_CALENDAR_REVISION");changeReason(input.changeReason);CalendarSlot slot=adminBlocked(id);long actual=slot.getRevision();
        if(slot.getStatus().equals("ARCHIVED")){if(replay(slot,revision,actor,"ARCHIVED",input.changeReason))return;throw new CalendarSlotFailure(409,"CALENDAR_SLOT_ARCHIVED");}
        if(revision!=actual)throw new CalendarSlotFailure(412,"CALENDAR_REVISION_CONFLICT");
        long beforeStart=slot.getStartAt(),beforeEnd=slot.getEndAt();String beforeStatus=slot.getStatus();
        slot.changedBy("ADMIN");slot.archive();repository.flush();audit(slot,actor,"ARCHIVED",actual,beforeStart,beforeEnd,beforeStatus,input.changeReason);
    }
    public Map<String,Object> adminAuditList(Authentication auth,String id,String query,String action,String sort,int page,int size){
        administrator(auth);uuid(id);if(repository.adminDetail(id)==null)throw new CalendarSlotFailure(404,"CALENDAR_SLOT_NOT_FOUND");page(page,size);
        if(query==null||query.length()>255||!StandardCharsets.UTF_8.newEncoder().canEncode(query))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_AUDIT_SEARCH");for(int index=0;index<query.length();index++)if(Character.isISOControl(query.charAt(index)))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_AUDIT_SEARCH");
        String[] order=sort.split(",",-1);if(!Arrays.asList("","UPDATED","ARCHIVED").contains(action)||order.length!=2||!Arrays.asList("revision","occurredAt").contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new CalendarSlotFailure(400,"INVALID_CALENDAR_AUDIT_FILTER");
        List<Map<String,Object>> items=new ArrayList<>();String[] keys={"auditId","adminMemberId","action","beforeRevision","beforeStartAt","beforeEndAt","beforeStatus","afterRevision","afterSnapshotId","afterStartAt","afterEndAt","afterStatus","occurredAt"};
        for(Object[] row:repository.auditList(id,query,action,order[0],order[1].equals("desc"),page,size)){Map<String,Object> value=new LinkedHashMap<>();value.put("entityId",id);value.put("entityType","BLOCKED_SLOT");for(int index=0;index<keys.length;index++)value.put(keys[index],row[index]);items.add(value);}
        return pageView(items,repository.auditCount(id,query,action),page,size);
    }
    public Map<String,Object> adminAuditDetail(Authentication auth,String id,String auditId){
        administrator(auth);uuid(id);uuid(auditId);AdminAuditLog audit=repository.auditDetail(id,auditId);if(audit==null)throw new CalendarSlotFailure(404,"CALENDAR_AUDIT_NOT_FOUND");CalendarSlotSnapshot after=audit.getAfterSnapshot();
        Map<String,Object> value=new LinkedHashMap<>();value.put("auditId",auditId);value.put("entityId",id);value.put("entityType","BLOCKED_SLOT");value.put("adminMemberId",audit.getAdminMemberId());value.put("action",audit.getAction());value.put("beforeRevision",audit.getBeforeRevision());value.put("beforeStartAt",audit.getBeforeStartAt());value.put("beforeEndAt",audit.getBeforeEndAt());value.put("beforeStatus",audit.getBeforeStatus());value.put("afterRevision",audit.getAfterRevision());value.put("afterStartAt",after.getStartAt());value.put("afterEndAt",after.getEndAt());value.put("afterStatus",after.getStatus());value.put("afterSnapshotId",after.getSnapshotId());value.put("occurredAt",audit.getOccurredAt());value.put("changeReason",auditReason(audit));return value;
    }

}
