package kr.gcare.persistence.satisfaction;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.match.MatchRequest;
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
    public void insert(SatisfactionReview report){entityManager.persist(report);entityManager.flush();}
}
