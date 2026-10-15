package kr.gcare.persistence.notification;

import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationEventRepository {
    @PersistenceContext private EntityManager entityManager;
    @org.springframework.beans.factory.annotation.Autowired private NotificationDispatchRepository dispatches;
    /** Persists the event and its initial dispatches in the caller's transaction (outbox); sending happens later, outside it. */
    public void insert(NotificationEvent event){entityManager.persist(event);entityManager.flush();dispatches.createForEvent(event);}
    private Predicate[] conditions(CriteriaBuilder b,Root<NotificationEvent> r,Expression<String> submissionId,String query,String id,String kind,String recipient) {
        List<Predicate> conditions=new ArrayList<>();if(id!=null)conditions.add(b.equal(r.get("eventId"),id));
        if(!kind.isEmpty())conditions.add(b.equal(r.get("eventKind"),kind));
        if(!recipient.isEmpty())conditions.add(b.equal(r.get("recipientMemberId"),recipient));
        if(!query.isEmpty()) {
            String pattern="%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            conditions.add(b.or(b.like(b.lower(r.get("businessSendKey")),pattern,'!'),b.like(b.lower(r.get("recipientMemberId")),pattern,'!'),
                b.like(b.lower(submissionId),pattern,'!')));
        }
        return conditions.toArray(new Predicate[0]);
    }
    public List<Object[]> metadata(String query,String id,String sort,boolean descending,int page,int size,String kind,String recipient) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> q=b.createQuery(Object[].class);Root<NotificationEvent> r=q.from(NotificationEvent.class);
        // Matching events have no review decision, so the decision and submission joins are outer joins.
        Join<Object,Object> decision=r.join("decision",JoinType.LEFT);Join<Object,Object> submission=decision.join("submission",JoinType.LEFT);
        q.multiselect(r.get("eventId"),r.get("businessSendKey"),r.get("eventKind"),b.coalesce(decision.<String>get("decisionId"),r.<String>get("matchEventId")),submission.get("submissionId"),r.get("recipientMemberId"),r.get("createdAt"))
            .where(conditions(b,r,submission.<String>get("submissionId"),query,id,kind,recipient)).orderBy(descending?b.desc(r.get(sort)):b.asc(r.get(sort)),b.asc(r.get("eventId")));
        return entityManager.createQuery(q).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(String query,String kind,String recipient) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<NotificationEvent> r=q.from(NotificationEvent.class);
        Join<Object,Object> decision=r.join("decision",JoinType.LEFT);Join<Object,Object> submission=decision.join("submission",JoinType.LEFT);
        q.select(b.count(r)).where(conditions(b,r,submission.<String>get("submissionId"),query,null,kind,recipient));return entityManager.createQuery(q).getSingleResult();
    }
}
