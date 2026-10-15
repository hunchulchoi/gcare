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
    public List<Object[]> childReferences(String snapshot) {
        return entityManager.createQuery("select c.childSnapshotId,c.childId from DemandChildSnapshot c where c.demandSnapshot.demandSnapshotId=:id order by c.childId",Object[].class)
            .setParameter("id",snapshot).getResultList();
    }
    public List<Object[]> counts(Collection<String> children,long start,long end) {
        return entityManager.createQuery("select c.childId,r.status,r.caregiverId,count(r) from MatchRequest r join r.children c where c.childId in :children and r.careStartAt=:start and r.careEndAt=:end and r.status in ('REQUESTED','APPROVED','CONFIRMED') group by c.childId,r.status,r.caregiverId",Object[].class)
            .setParameter("children",children).setParameter("start",start).setParameter("end",end).getResultList();
    }
    /** Latest decision per item (result, validFrom, validTo) on the caregiver's most recently reviewed profile submission. */
    public List<Object[]> currentReviewDecisions(String caregiver) {
        return entityManager.createQuery("select d.result,d.validFrom,d.validTo from ReviewDecision d where d.submission.working.memberId=:caregiver "
            +"and d.submission.submissionNo=(select max(s.submissionNo) from ReviewDecision x join x.submission s where s.working.memberId=:caregiver) "
            +"and not exists (select n.decisionId from ReviewDecision n where n.submission=d.submission and n.itemKey=d.itemKey and n.decisionNo>d.decisionNo)",Object[].class)
            .setParameter("caregiver",caregiver).getResultList();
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
    public MatchRequest insert(String owner,String demandId,String snapshot,String caregiver,long start,long end,List<Object[]> childRows) {
        List<DemandChildSnapshot> children=new ArrayList<>();
        for(Object[] row:childRows)children.add(entityManager.getReference(DemandChildSnapshot.class,(String)row[0]));
        MatchRequest request=new MatchRequest(owner,entityManager.getReference(CareDemand.class,demandId),entityManager.getReference(CareDemandSnapshot.class,snapshot),caregiver,start,end,children);
        entityManager.persist(request);entityManager.persist(new MatchEvent(request,owner));entityManager.flush();return request;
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
    public void appendCancellation(MatchRequest request,String owner) {
        entityManager.persist(new MatchEvent(request,owner,"REQUESTED","CANCELLED",request.getUpdatedAt()));entityManager.flush();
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
    public void appendCaregiverDecision(MatchRequest request,String caregiver) {
        entityManager.persist(new MatchEvent(request,caregiver,"CAREGIVER","REQUESTED",request.getStatus(),request.getUpdatedAt()));entityManager.flush();
    }
    public void claimConfirmedSchedule(MatchRequest request) {
        entityManager.persist(new MatchConfirmedSchedule(request));entityManager.flush();
    }
    public void appendConfirmation(MatchRequest request,String actor,String role,String previous,String evidence) {
        entityManager.persist(new MatchEvent(request,actor,role,previous,request.getStatus(),request.getUpdatedAt(),evidence));entityManager.flush();
    }
    private static final String LIST_COLUMNS="select r.matchRequestId,r.snapshot.demandSnapshotId,r.caregiverId,r.status,r.careStartAt,r.careEndAt,r.createdAt,r.demand.demandId,r.updatedAt,r.cancelCause,r.userConfirmed,r.caregiverConfirmed from MatchRequest r where ";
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
