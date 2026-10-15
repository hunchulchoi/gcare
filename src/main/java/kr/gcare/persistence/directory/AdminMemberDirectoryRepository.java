package kr.gcare.persistence.directory;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.voucher.VoucherEligibleUser;
import org.springframework.stereotype.Repository;

/** Scalar, read-only queries for the admin member directory. No encrypted columns are selected. */
@Repository
public class AdminMemberDirectoryRepository {
    @PersistenceContext private EntityManager entityManager;

    /** One row per profile author: memberId, profileId, revision, updatedAt. */
    public List<Object[]> caregiverAuthors() {
        return entityManager.createQuery("select p.memberId,p.profileId,p.revision,p.updatedAt from CaregiverProfileWorking p",Object[].class).getResultList();
    }
    /** One row per demand author: memberId, demandCount, activeDemandCount, latest updatedAt. */
    public List<Object[]> careUserAuthors() {
        return entityManager.createQuery("select d.memberId,count(d),sum(case when d.archivedAt is null then 1 else 0 end),max(d.updatedAt) "
            +"from CareDemand d group by d.memberId",Object[].class).getResultList();
    }
    public List<Object[]> submissions(Collection<String> owners) {
        if(owners.isEmpty())return Collections.emptyList();
        return entityManager.createQuery("select s.working.memberId,count(s),max(s.submittedAt) from CaregiverProfileRevision s "
            +"where s.working.memberId in :owners group by s.working.memberId",Object[].class).setParameter("owners",owners).getResultList();
    }
    public List<Object[]> children(Collection<String> owners) {
        if(owners.isEmpty())return Collections.emptyList();
        return entityManager.createQuery("select c.memberId,count(c),sum(case when c.archivedAt is null then 1 else 0 end) "
            +"from Child c where c.memberId in :owners group by c.memberId",Object[].class).setParameter("owners",owners).getResultList();
    }

    // ---- detail ----
    /** profileId, revision, updatedAt of the author's working profile, or null. */
    public Object[] profile(String memberId) {
        List<Object[]> rows=entityManager.createQuery("select p.profileId,p.revision,p.updatedAt from CaregiverProfileWorking p where p.memberId=:m",Object[].class)
            .setParameter("m",memberId).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    /** count, latest submittedAt. */
    public Object[] submissionSummary(String memberId) {
        return entityManager.createQuery("select count(s),max(s.submittedAt) from CaregiverProfileRevision s where s.working.memberId=:m",Object[].class)
            .setParameter("m",memberId).getSingleResult();
    }
    /** validTo (nullable) of each current approval: the latest decision of every submission item, when it approves. */
    public List<String> currentApprovalExpiries(String memberId) {
        return entityManager.createQuery("select r.validTo from ReviewDecision r where r.result='APPROVE' and r.submission.working.memberId=:m "
            +"and not exists (select 1 from ReviewDecision n where n.submission=r.submission and n.itemKey=r.itemKey and n.decisionNo>r.decisionNo)",String.class)
            .setParameter("m",memberId).getResultList();
    }
    /** latest versionNo, its publishedAt; null when never published. */
    public Object[] latestPublic(String memberId) {
        List<Object[]> rows=entityManager.createQuery("select p.versionNo,p.publishedAt from CaregiverProfilePublic p where p.memberId=:m order by p.versionNo desc",Object[].class)
            .setParameter("m",memberId).setMaxResults(1).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    /** status, count of match requests where the member is the caregiver or the requesting user. */
    public List<Object[]> matchStatuses(String memberId,boolean caregiver) {
        return entityManager.createQuery("select m.status,count(m) from MatchRequest m where m."+(caregiver?"caregiverId":"memberId")+"=:m group by m.status",Object[].class)
            .setParameter("m",memberId).getResultList();
    }
    public long activityReports(String caregiverId) {
        return entityManager.createQuery("select count(a) from ActivityReport a where a.reporterMemberId=:m",Long.class).setParameter("m",caregiverId).getSingleResult();
    }
    /** count, completed count of reviews received by the caregiver or written by the user. */
    public Object[] reviews(String memberId,boolean caregiver) {
        return entityManager.createQuery("select count(r),sum(case when r.completed=:done then 1 else 0 end) from SatisfactionReview r where r."
            +(caregiver?"caregiverId":"reviewerMemberId")+"=:m",Object[].class).setParameter("done",Boolean.TRUE).setParameter("m",memberId).getSingleResult();
    }
    public VoucherEligibleUser voucherEligibility(String memberId){return entityManager.find(VoucherEligibleUser.class,memberId);}
    /** demandCount, activeDemandCount. */
    public Object[] demandSummary(String memberId) {
        return entityManager.createQuery("select count(d),sum(case when d.archivedAt is null then 1 else 0 end) from CareDemand d where d.memberId=:m",Object[].class)
            .setParameter("m",memberId).getSingleResult();
    }
    public Object[] childSummary(String memberId) {
        return entityManager.createQuery("select count(c),sum(case when c.archivedAt is null then 1 else 0 end) from Child c where c.memberId=:m",Object[].class)
            .setParameter("m",memberId).getSingleResult();
    }
}
