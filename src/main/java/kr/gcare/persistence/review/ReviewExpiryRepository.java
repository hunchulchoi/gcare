package kr.gcare.persistence.review;

import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewExpiryRepository {
    @PersistenceContext private EntityManager entityManager;
    public List<Object[]> list(ReviewExpirySearch search,int page,int size) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> q=b.createQuery(Object[].class);Root<ReviewDecision> r=q.from(ReviewDecision.class);
        Path<?> s=r.get("submission"),p=r.get("publication");
        Path<?> order="memberId".equals(search.sort)?s.get("working").get("memberId"):r.get(search.sort);
        q.multiselect(r.get("decisionId"),s.get("submissionId"),s.get("working").get("memberId"),p.get("category").get("code"),
            p.get("publicationId"),p.get("name"),r.get("itemKey"),r.get("decisionNo"),r.get("result"),r.get("validFrom"),r.get("validTo"),r.get("decidedAt"))
            .where(search.conditions(b,q,r)).orderBy(search.descending?b.desc(order):b.asc(order),b.asc(r.get("decisionId")));
        return entityManager.createQuery(q).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(ReviewExpirySearch search) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<ReviewDecision> r=q.from(ReviewDecision.class);
        q.select(b.count(r)).where(search.conditions(b,q,r));return entityManager.createQuery(q).getSingleResult();
    }
    /** Whether the caregiver has a current (latest per item) approval ending on {@code validTo}. */
    public boolean hasCurrentExpiry(String memberId,String validTo){return count(ReviewExpirySearch.forMember(memberId,validTo))>0;}
    /** Dispatch statuses per notice business key. A key whose event has no dispatch maps to an empty set; an unknown key is absent. */
    public Map<String,Set<String>> noticeStatuses(Collection<String> keys) {
        Map<String,Set<String>> result=new HashMap<>();if(keys.isEmpty())return result;
        for(String key:entityManager.createQuery("select e.businessSendKey from NotificationEvent e where e.businessSendKey in :k",String.class).setParameter("k",keys).getResultList())
            result.put(key,new HashSet<String>());
        for(Object[] row:entityManager.createQuery("select d.event.businessSendKey,d.status from NotificationDispatch d where d.event.businessSendKey in :k",Object[].class).setParameter("k",keys).getResultList())
            result.get((String)row[0]).add((String)row[1]);
        return result;
    }
}
