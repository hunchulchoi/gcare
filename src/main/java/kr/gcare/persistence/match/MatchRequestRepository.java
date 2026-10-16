package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.demand.*;
import org.springframework.stereotype.Repository;

@Repository
public class MatchRequestRepository {
    @PersistenceContext private EntityManager entityManager;
    public List<Object[]> snapshot(String id,String owner) {
        return entityManager.createQuery("select s.demandSnapshotId,s.conditionPayload,s.demand.demandId from CareDemandSnapshot s where s.demandSnapshotId=:id and s.memberId=:owner",Object[].class)
            .setParameter("id",id).setParameter("owner",owner).getResultList();
    }
    /** Immutable request snapshot source: {snapshot id, owner id, encrypted detailed address}. */
    public Object[] sensitiveSource(String requestId) {
        List<Object[]> rows=entityManager.createQuery("select s.demandSnapshotId,s.memberId,s.addressDetail from MatchRequest r join r.snapshot s where r.matchRequestId=:id",Object[].class)
            .setParameter("id",requestId).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    /** Child snapshot copies linked to the request: {original child id, child payload}, in a stable order. */
    public List<Object[]> sensitiveChildren(String requestId) {
        return entityManager.createQuery("select c.childId,c.childPayload from MatchRequest r join r.children c where r.matchRequestId=:id order by c.childId",Object[].class)
            .setParameter("id",requestId).getResultList();
    }
    public List<Object[]> childReferences(String snapshot) {
        return entityManager.createQuery("select c.childSnapshotId,c.childId from DemandChildSnapshot c where c.demandSnapshot.demandSnapshotId=:id order by c.childId",Object[].class)
            .setParameter("id",snapshot).getResultList();
    }
    public List<Object[]> counts(Collection<String> children,long start,long end) {
        return entityManager.createQuery("select c.childId,r.status,r.caregiverId,count(r) from MatchRequest r join r.children c where c.childId in :children and r.careStartAt=:start and r.careEndAt=:end and r.status in ('REQUESTED','APPROVED','CONFIRMED') group by c.childId,r.status,r.caregiverId",Object[].class)
            .setParameter("children",children).setParameter("start",start).setParameter("end",end).getResultList();
    }
    public List<Object[]> listSlotTargets(String owner,Collection<String> requestIds){return slotTargets(owner,requestIds,false);}
    public List<Object[]> caregiverSlotTargets(String caregiver,Collection<String> requestIds){return slotTargets(caregiver,requestIds,true);}
    private List<Object[]> slotTargets(String member,Collection<String> requestIds,boolean caregiver) {
        if(requestIds.isEmpty())return Collections.emptyList();
        return entityManager.createQuery("select distinct subject.matchRequestId,linked.childId,peer.status,peer.caregiverId "
            +"from MatchRequest subject join subject.children linked, MatchRequest peer join peer.children peerChild "
            +"where "+(caregiver?"subject.caregiverId":"subject.memberId")+"=:member and subject.matchRequestId in :ids and linked.childId=peerChild.childId "
            +"and subject.careStartAt=peer.careStartAt and subject.careEndAt=peer.careEndAt "
            +"and peer.status in ('REQUESTED','APPROVED','CONFIRMED')",Object[].class)
            .setParameter("member",member).setParameter("ids",requestIds).getResultList();
    }
    public MatchEvent insert(String owner,String demandId,String snapshot,String caregiver,long start,long end,List<Object[]> childRows) {
        List<DemandChildSnapshot> children=new ArrayList<>();
        for(Object[] row:childRows)children.add(entityManager.getReference(DemandChildSnapshot.class,(String)row[0]));
        MatchRequest request=new MatchRequest(owner,entityManager.getReference(CareDemand.class,demandId),entityManager.getReference(CareDemandSnapshot.class,snapshot),caregiver,start,end,children);
        MatchEvent event=new MatchEvent(request,owner);entityManager.persist(request);entityManager.persist(event);entityManager.flush();return event;
    }
    public List<Object[]> ownedView(String id,String owner) {
        return entityManager.createQuery("select r.matchRequestId,r.snapshot.demandSnapshotId,r.caregiverId,r.status,r.careStartAt,r.careEndAt,r.createdAt,r.demand.demandId,r.updatedAt,r.cancelCause from MatchRequest r where r.matchRequestId=:id and r.memberId=:owner",Object[].class)
            .setParameter("id",id).setParameter("owner",owner).getResultList();
    }
    public List<String> requestChildIds(String id,String owner) {
        return entityManager.createQuery("select c.childId from MatchRequest r join r.children c where r.matchRequestId=:id and r.memberId=:owner order by c.childId",String.class)
            .setParameter("id",id).setParameter("owner",owner).getResultList();
    }
    public MatchRequest lockOwned(String id,String owner) {
        List<MatchRequest> rows=entityManager.createQuery("select r from MatchRequest r where r.matchRequestId=:id and r.memberId=:owner",MatchRequest.class)
            .setParameter("id",id).setParameter("owner",owner).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public MatchEvent appendCancellation(MatchRequest request,String owner) {
        MatchEvent event=new MatchEvent(request,owner,"REQUESTED","CANCELLED",request.getUpdatedAt());entityManager.persist(event);entityManager.flush();return event;
    }
    public List<Object[]> caregiverView(String id,String caregiver) {
        return entityManager.createQuery("select r.matchRequestId,r.snapshot.demandSnapshotId,r.caregiverId,r.status,r.careStartAt,r.careEndAt,r.createdAt,r.demand.demandId,r.updatedAt,r.cancelCause,r.memberId from MatchRequest r where r.matchRequestId=:id and r.caregiverId=:caregiver",Object[].class)
            .setParameter("id",id).setParameter("caregiver",caregiver).getResultList();
    }
    public MatchRequest lockForCaregiver(String id,String caregiver) {
        List<MatchRequest> rows=entityManager.createQuery("select r from MatchRequest r where r.matchRequestId=:id and r.caregiverId=:caregiver",MatchRequest.class)
            .setParameter("id",id).setParameter("caregiver",caregiver).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    /** Half-open interval overlap: [start,end) intersects an existing CONFIRMED schedule of the caregiver. */
    public boolean hasConfirmedSchedule(String caregiver,long start,long end) {
        return entityManager.createQuery("select count(r) from MatchRequest r where r.caregiverId=:caregiver and r.status='CONFIRMED' and r.careStartAt<:end and r.careEndAt>:start",Long.class)
            .setParameter("caregiver",caregiver).setParameter("start",start).setParameter("end",end).getSingleResult()>0;
    }
    /** Locks every active request of the caregiver whose interval overlaps, in id order, so overlapping confirmations serialize. */
    public void lockCaregiverWindow(String caregiver,long start,long end) {
        entityManager.createQuery("select r from MatchRequest r where r.caregiverId=:caregiver and r.status in ('REQUESTED','APPROVED','CONFIRMED') and r.careStartAt<:end and r.careEndAt>:start order by r.matchRequestId",MatchRequest.class)
            .setParameter("caregiver",caregiver).setParameter("start",start).setParameter("end",end).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
    }
    public MatchEvent appendCaregiverDecision(MatchRequest request,String caregiver) {
        MatchEvent event=new MatchEvent(request,caregiver,"CAREGIVER","REQUESTED",request.getStatus(),request.getUpdatedAt());entityManager.persist(event);entityManager.flush();return event;
    }
    public void claimConfirmedSchedule(MatchRequest request) {
        entityManager.persist(new MatchConfirmedSchedule(request));entityManager.flush();
    }
    /** Releases the caregiver's schedule claim of a cancelled CONFIRMED match; the history stays in the match events. Safe when no claim exists. */
    public void releaseConfirmedSchedule(String matchRequestId) {
        entityManager.createQuery("delete from MatchConfirmedSchedule s where s.matchRequestId=:id").setParameter("id",matchRequestId).executeUpdate();
    }
    /** Appends the event of a status change made by {@code actor} (state already changed on the locked request). */
    public MatchEvent appendTransition(MatchRequest request,String actor,String role,String from) {
        MatchEvent event=new MatchEvent(request,actor,role,from,request.getStatus(),request.getUpdatedAt());entityManager.persist(event);entityManager.flush();return event;
    }
    public MatchEvent appendConfirmation(MatchRequest request,String actor,String role,String previous,String evidence) {
        MatchEvent event=new MatchEvent(request,actor,role,previous,request.getStatus(),request.getUpdatedAt(),evidence);entityManager.persist(event);entityManager.flush();return event;
    }
    /**
     * Id of the actor's own confirmation event, or null. A confirmation carries evidence and starts from REQUESTED or APPROVED;
     * the sensitive-access audit event starts from CONFIRMED. Used to compare a replayed confirmation memo.
     */
    public String confirmationEventId(String requestId,String actor) {
        List<String> ids=entityManager.createQuery("select e.eventId from MatchEvent e where e.request.matchRequestId=:id and e.actorMemberId=:actor and e.evidenceSnapshot is not null "
            +"and e.fromStatus in ('REQUESTED','APPROVED') order by e.occurredAt desc, e.eventId",String.class)
            .setParameter("id",requestId).setParameter("actor",actor).setMaxResults(1).getResultList();
        return ids.isEmpty()?null:ids.get(0);
    }
    /** The two parties of a request as {memberId, caregiverId}, or null when it does not exist. */
    public Object[] parties(String id) {
        List<Object[]> rows=entityManager.createQuery("select r.memberId,r.caregiverId from MatchRequest r where r.matchRequestId=:id",Object[].class).setParameter("id",id).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    private static final String LIST_COLUMNS="select r.matchRequestId,r.snapshot.demandSnapshotId,r.caregiverId,r.status,r.careStartAt,r.careEndAt,r.createdAt,r.demand.demandId,r.updatedAt,r.cancelCause,r.userConfirmed,r.caregiverConfirmed,r.confirmDeadlineAt,r.memberId from MatchRequest r where ";
    public long countForCaregiver(String caregiver,MatchRequestFilter filter){return count("r.caregiverId=:member",caregiver,filter,false);}
    public List<Object[]> listForCaregiver(String caregiver,MatchRequestFilter filter,int page,int size){return list("r.caregiverId=:member",caregiver,filter,false,page,size);}
    public long count(String owner,MatchRequestFilter filter){return count("r.memberId=:member",owner,filter,true);}
    public List<Object[]> list(String owner,MatchRequestFilter filter,int page,int size){return list("r.memberId=:member",owner,filter,true,page,size);}
    private long count(String scope,String member,MatchRequestFilter filter,boolean ownerSide) {
        TypedQuery<Long> query=entityManager.createQuery("select count(r) from MatchRequest r where "+conditions(scope,filter,ownerSide),Long.class);
        return bind(query,member,filter).getSingleResult();
    }
    private List<Object[]> list(String scope,String member,MatchRequestFilter filter,boolean ownerSide,int page,int size) {
        String direction=filter.isDescending()?" desc":" asc";
        // The sort attribute comes from the MatchRequestFilter whitelist (createdAt or careStartAt), never from request text.
        TypedQuery<Object[]> query=entityManager.createQuery(LIST_COLUMNS+conditions(scope,filter,ownerSide)+" order by r."+filter.getSortField()+direction+",r.matchRequestId"+direction,Object[].class);
        return bind(query,member,filter).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    /** Care period [careStartAt,careEndAt) overlaps the half-open range [from,to). */
    private String conditions(String scope,MatchRequestFilter filter,boolean ownerSide) {
        StringBuilder where=new StringBuilder(scope);
        if(!filter.getStatuses().isEmpty())where.append(" and r.status in :statuses");
        if(filter.getFrom()!=null)where.append(" and r.careEndAt>:from");
        if(filter.getTo()!=null)where.append(" and r.careStartAt<:to");
        if(filter.getQuery()!=null)where.append(ownerSide?" and (lower(r.caregiverId) like :q or lower(r.matchRequestId) like :q)":" and lower(r.matchRequestId) like :q");
        return where.toString();
    }
    private <T> TypedQuery<T> bind(TypedQuery<T> query,String member,MatchRequestFilter filter) {
        query.setParameter("member",member);
        if(!filter.getStatuses().isEmpty())query.setParameter("statuses",filter.getStatuses());
        if(filter.getFrom()!=null)query.setParameter("from",filter.getFrom());
        if(filter.getTo()!=null)query.setParameter("to",filter.getTo());
        // The service restricts q to identifier characters, so the pattern has no LIKE wildcard other than the ones added here.
        if(filter.getQuery()!=null)query.setParameter("q","%"+filter.getQuery().toLowerCase(Locale.ROOT)+"%");
        return query;
    }
}
