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
