package kr.gcare.persistence.calendar;

import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import kr.gcare.persistence.audit.AdminAuditLog;
import org.springframework.stereotype.Repository;

@Repository
public class CalendarSlotRepository {
    @PersistenceContext private EntityManager em;
    public CalendarSlot find(String id,String owner,boolean lock){
        List<CalendarSlot> rows=em.createQuery("select s from CalendarSlot s where s.slotId=:id and s.memberId=:owner",CalendarSlot.class).setParameter("id",id).setParameter("owner",owner).setLockMode(lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public CalendarSlot adminFind(String id){return em.find(CalendarSlot.class,id,LockModeType.PESSIMISTIC_WRITE);}
    public void audit(AdminAuditLog value){em.persist(value);}
    public AdminAuditLog auditRevision(String id,long revision){List<AdminAuditLog> rows=em.createQuery("select a from AdminAuditLog a where a.entityType='BLOCKED_SLOT' and a.entityId=:id and a.afterRevision=:revision",AdminAuditLog.class).setParameter("id",id).setParameter("revision",revision).getResultList();return rows.isEmpty()?null:rows.get(0);}
    public AdminAuditLog auditDetail(String id,String audit){List<AdminAuditLog> rows=em.createQuery("select a from AdminAuditLog a where a.entityType='BLOCKED_SLOT' and a.entityId=:id and a.auditId=:audit",AdminAuditLog.class).setParameter("id",id).setParameter("audit",audit).getResultList();return rows.isEmpty()?null:rows.get(0);}
    private String auditWhere(String action){return " from AdminAuditLog a where a.entityType='BLOCKED_SLOT' and a.entityId=:id"+(action.isEmpty()?"":" and a.action=:action")+" and (lower(a.adminMemberId) like :q escape '!' or lower(a.auditId) like :q escape '!')";}
    private <T> TypedQuery<T> auditQuery(TypedQuery<T> query,String id,String search,String action){if(!action.isEmpty())query.setParameter("action",action);return query.setParameter("id",id).setParameter("q","%"+search.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%");}
    public List<Object[]> auditList(String id,String search,String action,String sort,boolean descending,int page,int size){
        String order=sort.equals("revision")?"a.afterRevision":"a.occurredAt";
        String fields="select a.auditId,a.adminMemberId,a.action,a.beforeRevision,a.beforeStartAt,a.beforeEndAt,a.beforeStatus,a.afterRevision,a.afterSnapshot.snapshotId,a.afterSnapshot.startAt,a.afterSnapshot.endAt,a.afterSnapshot.status,a.occurredAt";
        return auditQuery(em.createQuery(fields+auditWhere(action)+" order by "+order+(descending?" desc":" asc")+",a.auditId asc",Object[].class),id,search,action).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long auditCount(String id,String search,String action){return auditQuery(em.createQuery("select count(a)"+auditWhere(action),Long.class),id,search,action).getSingleResult();}
    public void insert(CalendarSlot value){em.persist(value);}public void snapshot(CalendarSlotSnapshot value){em.persist(value);}public void flush(){em.flush();}
    public List<CalendarSlot> list(String owner,String search,Long from,Long to,String kind,String status,String sort,boolean descending,int page,int size){
        Objects.requireNonNull(owner,"Calendar owner required");
        CriteriaBuilder b=em.getCriteriaBuilder();CriteriaQuery<CalendarSlot> q=b.createQuery(CalendarSlot.class);Root<CalendarSlot> r=q.from(CalendarSlot.class);
        q.select(r).where(conditions(b,r,owner,search,from,to,kind,status));q.orderBy(descending?b.desc(r.get(sort)):b.asc(r.get(sort)),b.asc(r.get("slotId")));
        return em.createQuery(q).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(String owner,String search,Long from,Long to,String kind,String status){
        Objects.requireNonNull(owner,"Calendar owner required");
        CriteriaBuilder b=em.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<CalendarSlot> r=q.from(CalendarSlot.class);q.select(b.count(r)).where(conditions(b,r,owner,search,from,to,kind,status));return em.createQuery(q).getSingleResult();
    }
    private Predicate[] conditions(CriteriaBuilder b,Root<CalendarSlot> r,String owner,String search,Long from,Long to,String kind,String status){
        List<Predicate> p=new ArrayList<>();if(owner!=null)p.add(b.equal(r.get("memberId"),owner));if(!search.isEmpty())p.add(b.like(r.<String>get("slotId"),search+"%"));
        // Use the same [start,end) intersection as the calendar's day projection.
        if(from!=null)p.add(b.gt(r.<Long>get("endAt"),from));if(to!=null)p.add(b.lt(r.<Long>get("startAt"),to));
        if(!kind.isEmpty())p.add(b.equal(r.get("kind"),kind));if(!status.equals("ALL"))p.add(status.equals("ARCHIVED")?b.isNotNull(r.get("archivedAt")):b.isNull(r.get("archivedAt")));
        return p.toArray(new Predicate[0]);
    }
    public List<Object[]> adminList(String owner,String search,Long from,Long to,String kind,String status,String sort,boolean descending,int page,int size){
        CriteriaBuilder b=em.getCriteriaBuilder();CriteriaQuery<Object[]> q=b.createQuery(Object[].class);Root<CalendarSlot> r=q.from(CalendarSlot.class);
        q.multiselect(r.get("slotId"),r.get("memberId"),r.get("kind"),r.get("startAt"),r.get("endAt"),r.get("revision"),r.get("updatedAt"),r.get("archivedAt"),r.get("changeSource"));
        q.where(conditions(b,r,owner,search,from,to,kind,status));q.orderBy(descending?b.desc(r.get(sort)):b.asc(r.get(sort)),b.asc(r.get("slotId")));
        return em.createQuery(q).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long adminCount(String owner,String search,Long from,Long to,String kind,String status){
        CriteriaBuilder b=em.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<CalendarSlot> r=q.from(CalendarSlot.class);q.select(b.count(r)).where(conditions(b,r,owner,search,from,to,kind,status));return em.createQuery(q).getSingleResult();
    }
    public Object[] adminDetail(String id){
        List<Object[]> rows=em.createQuery("select s.slotId,s.memberId,s.kind,s.startAt,s.endAt,s.revision,s.updatedAt,s.archivedAt,s.changeSource from CalendarSlot s where s.slotId=:id",Object[].class).setParameter("id",id).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public List<CalendarSlotSnapshot> history(String id,int page,int size){return em.createQuery("select h from CalendarSlotSnapshot h where h.slot.slotId=:id order by h.sourceRevision desc,h.snapshotId asc",CalendarSlotSnapshot.class).setParameter("id",id).setFirstResult(page*size).setMaxResults(size).getResultList();}
    public long historyCount(String id){return em.createQuery("select count(h) from CalendarSlotSnapshot h where h.slot.slotId=:id",Long.class).setParameter("id",id).getSingleResult();}
    public CalendarSlotSnapshot snapshot(String id,String snapshot){List<CalendarSlotSnapshot> rows=em.createQuery("select h from CalendarSlotSnapshot h where h.slot.slotId=:id and h.snapshotId=:snapshot",CalendarSlotSnapshot.class).setParameter("id",id).setParameter("snapshot",snapshot).getResultList();return rows.isEmpty()?null:rows.get(0);}
}
