package kr.gcare.persistence.review;

import java.util.List;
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
}
