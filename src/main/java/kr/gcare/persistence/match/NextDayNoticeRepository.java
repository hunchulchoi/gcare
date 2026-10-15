package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

/** Read-only lookups for the next-day and manual reminders. Writing the reminder events is done by the service through the notification outbox. */
@Repository
public class NextDayNoticeRepository {
    @PersistenceContext private EntityManager entityManager;

    /** Ids of CONFIRMED matches whose care ended in [from, to). */
    public List<String> endedBetween(long from,long to) {
        return entityManager.createQuery("select m.matchRequestId from MatchRequest m where m.status = 'CONFIRMED' and m.careEndAt >= :from and m.careEndAt < :to order by m.careEndAt, m.matchRequestId",String.class)
            .setParameter("from",from).setParameter("to",to).getResultList();
    }
    /** Current {status, memberId, caregiverId, careEndAt} read from the database, or null when the match does not exist. */
    public Object[] current(String matchRequestId) {
        List<Object[]> rows=entityManager.createQuery("select m.status, m.memberId, m.caregiverId, m.careEndAt from MatchRequest m where m.matchRequestId = :id",Object[].class)
            .setParameter("id",matchRequestId).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public boolean hasActivityReport(String matchRequestId) {
        return entityManager.createQuery("select count(a) from ActivityReport a where a.matchRequestId = :id",Long.class).setParameter("id",matchRequestId).getSingleResult()>0;
    }
    public boolean hasCompletedReview(String matchRequestId) {
        return entityManager.createQuery("select count(r) from SatisfactionReview r where r.matchRequestId = :id and r.completed = :completed",Long.class).setParameter("completed",true).setParameter("id",matchRequestId).getSingleResult()>0;
    }
    public boolean eventExists(String businessSendKey) {
        return entityManager.createQuery("select count(e) from NotificationEvent e where e.businessSendKey = :k",Long.class).setParameter("k",businessSendKey).getSingleResult()>0;
    }
}
