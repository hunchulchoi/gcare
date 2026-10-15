package kr.gcare.persistence.review;

import java.util.List;
import javax.persistence.*;
import javax.persistence.criteria.*;
import kr.gcare.persistence.profile.CaregiverProfileRevision;
import kr.gcare.persistence.credential.CredentialDoc;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewDecisionRepository {
    @PersistenceContext private EntityManager entityManager;
    public boolean hasSubmission(String id) {
        return entityManager.createQuery("select count(s) from CaregiverProfileRevision s where s.submissionId=:id",Long.class).setParameter("id",id).getSingleResult()>0;
    }
    public CaregiverProfileRevision submission(String id,boolean lock){return entityManager.find(CaregiverProfileRevision.class,id,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);}
    public ReviewDecision find(String id){return entityManager.find(ReviewDecision.class,id);}
    public ReviewDecision latest(String submission,String item) {
        List<ReviewDecision> rows=entityManager.createQuery("select d from ReviewDecision d where d.submission.submissionId=:submission and d.itemKey=:item order by d.decisionNo desc",ReviewDecision.class)
            .setParameter("submission",submission).setParameter("item",item).setMaxResults(1).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public List<String> submittedCredentials(String submission) {
        return entityManager.createQuery("select c.credentialId from CaregiverProfileRevision s join s.credentials c where s.submissionId=:id order by c.credentialId",String.class)
            .setParameter("id",submission).getResultList();
    }
    public CredentialDoc credential(String id){return entityManager.find(CredentialDoc.class,id,LockModeType.PESSIMISTIC_WRITE);}
    public void insert(ReviewDecision decision){entityManager.persist(decision);entityManager.flush();}
    /** Latest decision per item (submissionId, result, validFrom, validTo) on the caregiver's most recently reviewed profile submission. */
    public List<Object[]> currentDecisions(String caregiver) {
        return entityManager.createQuery("select d.submission.submissionId,d.result,d.validFrom,d.validTo from ReviewDecision d where d.submission.working.memberId=:caregiver "
            +"and d.submission.submissionNo=(select max(s.submissionNo) from ReviewDecision x join x.submission s where s.working.memberId=:caregiver) "
            +"and not exists (select n.decisionId from ReviewDecision n where n.submission=d.submission and n.itemKey=d.itemKey and n.decisionNo>d.decisionNo)",Object[].class)
            .setParameter("caregiver",caregiver).getResultList();
    }
    /** Batch form of currentDecisions: (memberId, submissionId, result, validFrom, validTo) for every caregiver's most recently reviewed submission. */
    public List<Object[]> allCurrentDecisions() {
        return entityManager.createQuery("select d.submission.working.memberId,d.submission.submissionId,d.result,d.validFrom,d.validTo from ReviewDecision d "
            +"where d.submission.submissionNo=(select max(s.submissionNo) from ReviewDecision x join x.submission s where s.working.memberId=d.submission.working.memberId) "
            +"and not exists (select n.decisionId from ReviewDecision n where n.submission=d.submission and n.itemKey=d.itemKey and n.decisionNo>d.decisionNo)",Object[].class).getResultList();
    }
    public List<Object[]> list(String submission,ReviewDecisionSearch search,int page,int size) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> q=b.createQuery(Object[].class);Root<ReviewDecision> r=q.from(ReviewDecision.class);
        Path<?> s=r.get("submission"),p=r.get("publication");
        q.multiselect(r.get("decisionId"),s.get("submissionId"),s.get("working").get("memberId"),p.get("category").get("code"),
            p.get("publicationId"),p.get("name"),p.get("targetKind"),r.join("credential",JoinType.LEFT).get("credentialId"),
            r.join("previous",JoinType.LEFT).get("decisionId"),r.get("decisionNo"),r.get("result"),r.get("policyVersion"),
            r.get("reviewerMemberId"),r.get("validFrom"),r.get("validTo"),r.get("decidedAt"))
            .where(search.conditions(b,r,submission)).orderBy(search.descending?b.desc(r.get(search.sort)):b.asc(r.get(search.sort)),b.asc(r.get("decisionId")));
        return entityManager.createQuery(q).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(String submission,ReviewDecisionSearch search) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<ReviewDecision> r=q.from(ReviewDecision.class);
        q.select(b.count(r)).where(search.conditions(b,r,submission));return entityManager.createQuery(q).getSingleResult();
    }
}
