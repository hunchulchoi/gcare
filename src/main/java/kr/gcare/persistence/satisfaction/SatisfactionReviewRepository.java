package kr.gcare.persistence.satisfaction;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.match.MatchRequest;
import kr.gcare.persistence.voucher.VoucherClaimUsageLock;
import org.springframework.stereotype.Repository;

@Repository
public class SatisfactionReviewRepository {
    @PersistenceContext private EntityManager entityManager;
    public MatchRequest source(String id,String owner,boolean lock) {
        TypedQuery<MatchRequest> query=entityManager.createQuery("select r from MatchRequest r where r.matchRequestId=:id and r.memberId=:owner",MatchRequest.class)
            .setParameter("id",id).setParameter("owner",owner);
        // No child locks are acquired afterwards; confirmation retains its original child-before-request order.
        if(lock)query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        List<MatchRequest> rows=query.getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public boolean hasConfirmedSchedule(MatchRequest request) {
        return entityManager.createQuery("select count(s) from MatchConfirmedSchedule s where s.matchRequestId=:id and s.caregiverId=:caregiver and s.careStartAt=:start and s.careEndAt=:end",Long.class)
            .setParameter("id",request.getMatchRequestId()).setParameter("caregiver",request.getCaregiverId())
            .setParameter("start",request.getCareStartAt()).setParameter("end",request.getCareEndAt()).getSingleResult()>0;
    }
    public SatisfactionReview find(String id){return entityManager.find(SatisfactionReview.class,id);}
    /** Per caregiver: (caregiverId, count, scoreSum) of completed USED reviews with a score. Grouped, in chunks of 500 ids; review text is not selected. */
    public List<Object[]> aggregates(Collection<String> caregiverIds) {
        List<Object[]> result=new ArrayList<>();List<String> ids=new ArrayList<>(caregiverIds);
        for(int from=0;from<ids.size();from+=500)
            result.addAll(entityManager.createQuery("select r.caregiverId, count(r), sum(r.score) from SatisfactionReview r where r.caregiverId in :ids and r.completed = :completed and r.usageFlag = 'USED' and r.score is not null group by r.caregiverId",Object[].class)
                .setParameter("ids",ids.subList(from,Math.min(ids.size(),from+500))).setParameter("completed",true).getResultList());
        return result;
    }
    public long revisionCount(String id) {
        return entityManager.createQuery("select count(v) from SatisfactionReviewRevision v where v.matchRequestId=:id",Long.class).setParameter("id",id).getSingleResult();
    }
    public void insertRevision(SatisfactionReviewRevision revision){entityManager.persist(revision);}
    /** True while the usage is held by an active voucher claim (ICARE-39 usage lock). */
    public boolean claimed(String id) {
        return entityManager.createQuery("select count(l) from VoucherClaimUsageLock l where l.matchRequestId=:id",Long.class).setParameter("id",id).getSingleResult()>0;
    }
    public void flush(){entityManager.flush();}
    public void insert(SatisfactionReview report){entityManager.persist(report);entityManager.flush();}
}
