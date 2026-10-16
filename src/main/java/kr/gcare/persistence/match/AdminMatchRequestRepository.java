package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import kr.gcare.persistence.audit.AdminAuditLog;
import org.springframework.stereotype.Repository;

@Repository
public class AdminMatchRequestRepository {
    @PersistenceContext private EntityManager entityManager;
    public List<Object[]> list(String status,Long from,Long to,String prefix,Collection<String> nameIds,String sort,boolean descending,int page,int size) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> query=builder.createQuery(Object[].class);
        Root<MatchRequest> root=query.from(MatchRequest.class);
        // Scalar projection excludes snapshot payloads, addresses, child details and audit evidence.
        query.multiselect(root.get("matchRequestId"),root.get("snapshot").get("demandSnapshotId"),root.get("memberId"),
            root.get("caregiverId"),root.get("status"),root.get("careStartAt"),root.get("careEndAt"),root.get("createdAt"),
            root.get("demand").get("demandId"),root.get("updatedAt"),root.get("cancelCause"),root.get("confirmDeadlineAt"));
        query.where(conditions(builder,root,status,from,to,prefix,nameIds));
        query.orderBy(descending?builder.desc(root.get(sort)):builder.asc(root.get(sort)),builder.desc(root.get("matchRequestId")));
        return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(String status,Long from,Long to,String prefix,Collection<String> nameIds) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<Long> query=builder.createQuery(Long.class);
        Root<MatchRequest> root=query.from(MatchRequest.class);
        query.select(builder.count(root)).where(conditions(builder,root,status,from,to,prefix,nameIds));
        return entityManager.createQuery(query).getSingleResult();
    }
    private Predicate[] conditions(CriteriaBuilder builder,Root<MatchRequest> root,String status,Long from,Long to,String prefix,Collection<String> nameIds) {
        List<Predicate> filters=new ArrayList<>();
        if(!status.isEmpty())filters.add(builder.equal(root.get("status"),status));
        if(from!=null)filters.add(builder.greaterThan(root.<Long>get("careEndAt"),from));
        if(to!=null)filters.add(builder.lessThan(root.<Long>get("careStartAt"),to));
        if(prefix!=null) {
            // Party ID prefix (LIKE pattern already escaped with '!') or an exact ID found by display name.
            List<Predicate> any=new ArrayList<>();
            any.add(builder.like(root.<String>get("memberId"),prefix,'!'));any.add(builder.like(root.<String>get("caregiverId"),prefix,'!'));
            if(!nameIds.isEmpty()) {any.add(root.<String>get("memberId").in(nameIds));any.add(root.<String>get("caregiverId").in(nameIds));}
            filters.add(builder.or(any.toArray(new Predicate[0])));
        }
        return filters.toArray(new Predicate[0]);
    }
    public static final String AUDIT_TYPE="MATCH_REQUEST";
    /** The two parties as {memberId, caregiverId}, or null. */
    public Object[] parties(String id) {
        List<Object[]> rows=entityManager.createQuery("select r.memberId,r.caregiverId from MatchRequest r where r.matchRequestId=:id",Object[].class).setParameter("id",id).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public List<String> childIds(String id) {
        return entityManager.createQuery("select c.childId from MatchRequest r join r.children c where r.matchRequestId=:id order by c.childId",String.class).setParameter("id",id).getResultList();
    }
    public MatchRequest lock(String id) {
        List<MatchRequest> rows=entityManager.createQuery("select r from MatchRequest r where r.matchRequestId=:id",MatchRequest.class)
            .setParameter("id",id).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    /** Encrypted reason of a party's cancellation of a CONFIRMED match, or null. */
    public byte[] partyCancelReason(String id) {
        List<byte[]> rows=entityManager.createQuery("select r.cancelReason from MatchRequest r where r.matchRequestId=:id",byte[].class).setParameter("id",id).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    /** Releases the caregiver's schedule claim of a cancelled CONFIRMED match. Safe when no claim exists. */
    public void releaseConfirmedSchedule(String matchRequestId) {
        entityManager.createQuery("delete from MatchConfirmedSchedule s where s.matchRequestId=:id").setParameter("id",matchRequestId).executeUpdate();
    }
    public MatchEvent appendAdminCancellation(MatchRequest request,String admin,String from) {
        MatchEvent event=new MatchEvent(request,admin,"ADMIN",from,request.getStatus(),request.getUpdatedAt());entityManager.persist(event);entityManager.flush();return event;
    }
    /** Number of administrator corrections already recorded; the next audit entry takes this plus one as its revision. */
    public long auditCount(String id) {
        return entityManager.createQuery("select count(a) from AdminAuditLog a where a.entityType=:type and a.entityId=:id",Long.class)
            .setParameter("type",AUDIT_TYPE).setParameter("id",id).getSingleResult();
    }
    public void audit(AdminAuditLog log){entityManager.persist(log);entityManager.flush();}
    /** List-shaped row of one request (same columns as {@link #list}), or null. */
    public Object[] row(String id) {
        List<Object[]> rows=entityManager.createQuery("select r.matchRequestId,r.snapshot.demandSnapshotId,r.memberId,r.caregiverId,r.status,r.careStartAt,r.careEndAt,r.createdAt,r.demand.demandId,r.updatedAt,r.cancelCause,r.confirmDeadlineAt from MatchRequest r where r.matchRequestId=:id",Object[].class)
            .setParameter("id",id).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    /** Timeline rows {eventId, from, to, actorMemberId, actorRole, evidenceSnapshot, occurredAt}; the caller must reduce the evidence to a type. */
    public List<Object[]> events(String id) {
        return entityManager.createQuery("select e.eventId,e.fromStatus,e.toStatus,e.actorMemberId,e.actorRole,e.evidenceSnapshot,e.occurredAt from MatchEvent e where e.request.matchRequestId=:id order by e.occurredAt,e.eventId",Object[].class)
            .setParameter("id",id).getResultList();
    }
    public List<AdminAuditLog> audits(String id) {
        return entityManager.createQuery("select a from AdminAuditLog a where a.entityType=:type and a.entityId=:id order by a.afterRevision",AdminAuditLog.class)
            .setParameter("type",AUDIT_TYPE).setParameter("id",id).getResultList();
    }
}
