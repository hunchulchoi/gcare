package kr.gcare.persistence.profile;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class CaregiverProfilePublicRepository {
    @PersistenceContext private EntityManager entityManager;
    public CaregiverProfileRevision submission(String id){return entityManager.find(CaregiverProfileRevision.class,id);}
    /** Latest publication of the submission, or null. */
    public CaregiverProfilePublic latestForSubmission(String submissionId) {
        return first(entityManager.createQuery("select p from CaregiverProfilePublic p where p.submission.submissionId=:id order by p.versionNo desc",CaregiverProfilePublic.class)
            .setParameter("id",submissionId));
    }
    public CaregiverProfilePublic latestForMember(String member) {
        return first(entityManager.createQuery("select p from CaregiverProfilePublic p where p.memberId=:member order by p.versionNo desc",CaregiverProfilePublic.class)
            .setParameter("member",member));
    }
    /** Latest publication per submission for the given submissions (queried in chunks of 500 ids). */
    public Map<String,CaregiverProfilePublic> latestForSubmissions(Collection<String> submissionIds) {
        Map<String,CaregiverProfilePublic> result=new HashMap<>();List<String> ids=new ArrayList<>(submissionIds);
        for(int from=0;from<ids.size();from+=500)
            for(CaregiverProfilePublic row:entityManager.createQuery("select p from CaregiverProfilePublic p where p.submission.submissionId in :ids order by p.versionNo desc",CaregiverProfilePublic.class)
                    .setParameter("ids",ids.subList(from,Math.min(ids.size(),from+500))).getResultList())result.putIfAbsent(row.getSubmissionId(),row);
        return result;
    }
    public long nextVersion(String member) {
        Long max=entityManager.createQuery("select max(p.versionNo) from CaregiverProfilePublic p where p.memberId=:member",Long.class).setParameter("member",member).getSingleResult();
        return max==null?1:max+1;
    }
    public void insert(CaregiverProfilePublic value){entityManager.persist(value);entityManager.flush();}
    /** Every caregiver that has at least one review decision; candidates for republishing after a visibility rule change. */
    public List<String> reviewedMembers() {
        return entityManager.createQuery("select distinct d.submission.working.memberId from ReviewDecision d order by d.submission.working.memberId",String.class).getResultList();
    }
    private CaregiverProfilePublic first(TypedQuery<CaregiverProfilePublic> query){List<CaregiverProfilePublic> rows=query.setMaxResults(1).getResultList();return rows.isEmpty()?null:rows.get(0);}
}
