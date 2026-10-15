package kr.gcare.persistence.voucher;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.match.MatchRequest;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherClaimRepository {
    @PersistenceContext private EntityManager entityManager;

    /** Usage of the member that may be claimed; the claimability policy supplies the conditions on the usage and its review. */
    private static final String USAGE_FROM=" from MatchRequest r, SatisfactionReview s where s.matchRequestId=r.matchRequestId and r.memberId=:member and s.reviewerMemberId=:member";
    private static final String UNCLAIMED=" and not exists (select l.matchRequestId from VoucherClaimUsageLock l where l.matchRequestId=r.matchRequestId)";
    private final String usage;
    public VoucherClaimRepository(VoucherClaimabilityPolicy policy){usage=USAGE_FROM+policy.condition();}

    public List<Object[]> claimable(String member,long now,String query,boolean ascending,int page,int size) {
        TypedQuery<Object[]> jpql=entityManager.createQuery("select r.matchRequestId,r.caregiverId,r.careStartAt,r.careEndAt"+usage+UNCLAIMED+search(query)
            +" order by r.careEndAt "+(ascending?"asc":"desc")+", r.matchRequestId asc",Object[].class);
        bind(jpql,member,now,query);
        return jpql.setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long countClaimable(String member,long now,String query) {
        TypedQuery<Long> jpql=entityManager.createQuery("select count(r)"+usage+UNCLAIMED+search(query),Long.class);
        bind(jpql,member,now,query);
        return jpql.getSingleResult();
    }
    private String search(String query){return query==null||query.isEmpty()?"":" and lower(r.caregiverId) like :pattern escape '\\'";}
    private void bind(Query jpql,String member,long now,String query) {
        jpql.setParameter("member",member).setParameter("now",now).setParameter("yes",Boolean.TRUE);
        if(query!=null&&!query.isEmpty())jpql.setParameter("pattern","%"+query.toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%");
    }

    /** The member's own requests among the ids, locked in id order so that concurrent claims of the same usages serialize. */
    public List<MatchRequest> lockOwned(String member,Collection<String> ids) {
        return entityManager.createQuery("select r from MatchRequest r where r.memberId=:member and r.matchRequestId in :ids order by r.matchRequestId",MatchRequest.class)
            .setParameter("member",member).setParameter("ids",ids).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
    }
    /** Ids among the given ones that satisfy every claim condition except being unclaimed. */
    public Set<String> claimConditionsMet(String member,long now,Collection<String> ids) {
        return new HashSet<>(entityManager.createQuery("select r.matchRequestId"+usage+" and r.matchRequestId in :ids",String.class)
            .setParameter("member",member).setParameter("now",now).setParameter("yes",Boolean.TRUE).setParameter("ids",ids).getResultList());
    }
    public Set<String> claimed(Collection<String> ids) {
        return new HashSet<>(entityManager.createQuery("select l.matchRequestId from VoucherClaimUsageLock l where l.matchRequestId in :ids",String.class)
            .setParameter("ids",ids).getResultList());
    }
    /** Whether the claimant's usage satisfies the claimability policy and is not claimed (the review's voucherClaimEligible flag). */
    public boolean isClaimable(String member,String matchRequestId) {
        return claimConditionsMet(member,System.currentTimeMillis(),Collections.singleton(matchRequestId)).contains(matchRequestId)&&!isClaimed(matchRequestId);
    }
    public boolean isClaimed(String matchRequestId) {
        return entityManager.createQuery("select count(l) from VoucherClaimUsageLock l where l.matchRequestId=:id",Long.class).setParameter("id",matchRequestId).getSingleResult()>0;
    }
    /** Newest non-archived amount rule version of the category, or null. */
    public VoucherAmountRule latestRule(String categoryCode) {
        List<VoucherAmountRule> rows=entityManager.createQuery("select r from VoucherAmountRule r where r.categoryCode=:code and r.archivedAt is null order by r.amountVersion desc",VoucherAmountRule.class)
            .setParameter("code",categoryCode).setMaxResults(1).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }

    public void insert(VoucherClaim claim){entityManager.persist(claim);}
    public void insert(VoucherClaimItem item){entityManager.persist(item);}
    public void lockUsage(String matchRequestId,VoucherClaim claim,Date at){entityManager.persist(new VoucherClaimUsageLock(matchRequestId,claim,at));}
    /** Frees the usages held by the claim (cancellation). */
    public void releaseUsages(String claimId) {
        entityManager.createQuery("delete from VoucherClaimUsageLock l where l.claim.claimId=:id").setParameter("id",claimId).executeUpdate();
    }
    /** The claim with a write lock, so that a cancellation and any other decision on it serialize. */
    public VoucherClaim lockClaim(String claimId){return entityManager.find(VoucherClaim.class,claimId,LockModeType.PESSIMISTIC_WRITE);}
    public void flush(){entityManager.flush();}
    /** The effective (highest sequence) payout record of a claim, or null. */
    public VoucherPayout latestPayout(String claimId) {
        List<VoucherPayout> rows=entityManager.createQuery("select p from VoucherPayout p where p.claimId=:id order by p.sequenceNo desc",VoucherPayout.class).setParameter("id",claimId).setMaxResults(1).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public VoucherClaim byRequest(String member,String key) {
        List<VoucherClaim> rows=entityManager.createQuery("select c from VoucherClaim c where c.memberId=:member and c.requestKey=:key",VoucherClaim.class)
            .setParameter("member",member).setParameter("key",key).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public VoucherClaim find(String claimId){return entityManager.find(VoucherClaim.class,claimId);}
    public List<VoucherClaimItem> items(String claimId) {
        return entityManager.createQuery("select i from VoucherClaimItem i where i.claimId=:id order by i.careStartAt, i.matchRequestId",VoucherClaimItem.class).setParameter("id",claimId).getResultList();
    }
    public List<VoucherClaim> claims(String member,boolean ascending,int page,int size) {
        return entityManager.createQuery("select c from VoucherClaim c where c.memberId=:member order by c.submittedAt "+(ascending?"asc":"desc")+", c.claimId",VoucherClaim.class)
            .setParameter("member",member).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long countClaims(String member) {
        return entityManager.createQuery("select count(c) from VoucherClaim c where c.memberId=:member",Long.class).setParameter("member",member).getSingleResult();
    }
    /** Claimant of a claim, or null; used by the work-note resolver. */
    public String owner(String claimId) {
        List<String> rows=entityManager.createQuery("select c.memberId from VoucherClaim c where c.claimId=:id",String.class).setParameter("id",claimId).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
}
