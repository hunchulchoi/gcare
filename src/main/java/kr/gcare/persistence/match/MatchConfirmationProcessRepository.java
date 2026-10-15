package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

/** Lookups and row locks of the confirmation deadline process (ICARE-26). */
@Repository
public class MatchConfirmationProcessRepository {
    @PersistenceContext private EntityManager entityManager;

    /** Ids (ascending, the lock order) of APPROVED requests whose confirmation deadline is strictly before {@code now}. */
    public List<String> expiredApprovals(Date now) {
        return entityManager.createQuery("select r.matchRequestId from MatchRequest r where r.status='APPROVED' and r.confirmDeadlineAt<:now order by r.matchRequestId",String.class)
            .setParameter("now",now).getResultList();
    }
    /** Ids (ascending) of APPROVED requests that the caregiver approved in [from,to); the approval is the REQUESTED to APPROVED event. */
    public List<String> approvedBetween(Date from,Date to) {
        return entityManager.createQuery("select distinct r.matchRequestId from MatchRequest r where r.status='APPROVED' and exists "
            +"(select e.eventId from MatchEvent e where e.request=r and e.fromStatus='REQUESTED' and e.toStatus='APPROVED' and e.occurredAt>=:from and e.occurredAt<:to) order by r.matchRequestId",String.class)
            .setParameter("from",from).setParameter("to",to).getResultList();
    }
    public MatchRequest lock(String id) {
        List<MatchRequest> rows=entityManager.createQuery("select r from MatchRequest r where r.matchRequestId=:id",MatchRequest.class)
            .setParameter("id",id).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public MatchEvent appendSystemCancellation(MatchRequest request) {
        MatchEvent event=new MatchEvent(request,"SYSTEM","SYSTEM","APPROVED",request.getStatus(),request.getUpdatedAt());entityManager.persist(event);entityManager.flush();return event;
    }
    public boolean eventExists(String businessSendKey) {
        return entityManager.createQuery("select count(e) from NotificationEvent e where e.businessSendKey=:k",Long.class).setParameter("k",businessSendKey).getSingleResult()>0;
    }
}
