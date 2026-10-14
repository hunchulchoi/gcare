package kr.gcare.persistence.review;

import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class CaregiverReviewRepository {
    @PersistenceContext private EntityManager entityManager;
    public boolean ownsSubmission(String owner,String source) {
        return entityManager.createQuery("select count(s) from CaregiverProfileRevision s where s.working.memberId=:owner and s.submissionId=:source",Long.class)
            .setParameter("owner",owner).setParameter("source",source).getSingleResult()>0;
    }
    public boolean invalidReferences(String owner,String source) {
        return entityManager.createQuery("select count(d) from ReviewDecision d where d.submission.submissionId=:source and d.submission.working.memberId=:owner and ("
            +"d.publication.targetKind not in ('PROFILE','CREDENTIAL') or (d.publication.targetKind='PROFILE' and d.credential is not null)"
            +" or (d.publication.targetKind='CREDENTIAL' and d.credential is null) or (d.credential is not null and d.credential.credentialId not in"
            +" (select c.credentialId from CaregiverProfileRevision s join s.credentials c where s.submissionId=:source and c.working.memberId=:owner)))",Long.class)
            .setParameter("source",source).setParameter("owner",owner).getSingleResult()>0;
    }
    public List<Object[]> metadata(String owner,String source,CaregiverReviewSearch search,String id,int page,int size) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> q=b.createQuery(Object[].class);Root<ReviewDecision> r=q.from(ReviewDecision.class);
        Path<?> p=r.get("publication");Join<?,?> file=r.join("credential",JoinType.LEFT);
        q.multiselect(r.get("decisionId"),r.get("submission").get("submissionId"),p.get("publicationId"),p.get("category").get("code"),p.get("name"),p.get("targetKind"),
            file.get("credentialId"),file.get("documentType"),file.get("documentVersion"),r.get("decisionNo"),r.get("result"),r.get("validFrom"),r.get("validTo"),r.get("decidedAt"));
        List<Predicate> conditions=new ArrayList<>(Arrays.asList(search.conditions(b,q,r,source,owner)));if(id!=null)conditions.add(b.equal(r.get("decisionId"),id));
        q.where(conditions.toArray(new Predicate[0])).orderBy(search.descending?b.desc(r.get(search.sort)):b.asc(r.get(search.sort)),b.asc(r.get("decisionId")));
        return entityManager.createQuery(q).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(String owner,String source,CaregiverReviewSearch search) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<ReviewDecision> r=q.from(ReviewDecision.class);
        q.select(b.count(r)).where(search.conditions(b,q,r,source,owner));return entityManager.createQuery(q).getSingleResult();
    }
    public boolean current(String owner,String source,String id) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<ReviewDecision> r=q.from(ReviewDecision.class);
        q.select(b.count(r)).where(b.equal(r.get("submission").get("working").get("memberId"),owner),b.equal(r.get("submission").get("submissionId"),source),
            b.equal(r.get("decisionId"),id),CaregiverReviewSearch.latest(b,q,r));return entityManager.createQuery(q).getSingleResult()>0;
    }
}
