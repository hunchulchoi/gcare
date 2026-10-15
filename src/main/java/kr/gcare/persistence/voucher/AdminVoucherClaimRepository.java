package kr.gcare.persistence.voucher;

import java.util.*;
import javax.persistence.*;
import kr.gcare.persistence.audit.AdminAuditLog;
import org.springframework.stereotype.Repository;

/** Administrator reads of voucher claims (ICARE-40). The list, its summary and the export share one where clause builder. */
@Repository
public class AdminVoucherClaimRepository {
    public static final String AUDIT_TYPE="VOUCHER_CLAIM";
    @PersistenceContext private EntityManager entityManager;

    /** Search conditions; null or empty means "not filtered". {@code idPrefix} is already lower-cased and escaped with {@code !}. */
    public static final class Filter {
        public String status,memberId,categoryCode,idPrefix;public Long from,to;
        String where(String alias) {
            StringBuilder jpql=new StringBuilder(" where 1=1");
            if(status!=null)jpql.append(" and ").append(alias).append(".status=:status");
            if(memberId!=null)jpql.append(" and ").append(alias).append(".memberId=:memberId");
            if(categoryCode!=null)jpql.append(" and ").append(alias).append(".categoryCode=:categoryCode");
            if(idPrefix!=null)jpql.append(" and lower(").append(alias).append(".claimId) like :idPrefix escape '!'");
            if(from!=null)jpql.append(" and ").append(alias).append(".submittedAt>=:from");
            if(to!=null)jpql.append(" and ").append(alias).append(".submittedAt<:to");
            return jpql.toString();
        }
        void bind(Query query) {
            if(status!=null)query.setParameter("status",status);
            if(memberId!=null)query.setParameter("memberId",memberId);
            if(categoryCode!=null)query.setParameter("categoryCode",categoryCode);
            if(idPrefix!=null)query.setParameter("idPrefix",idPrefix);
            if(from!=null)query.setParameter("from",new Date(from),TemporalType.TIMESTAMP);
            if(to!=null)query.setParameter("to",new Date(to),TemporalType.TIMESTAMP);
        }
    }

    public List<VoucherClaim> claims(Filter filter,String sortProperty,boolean ascending,int page,int size) {
        TypedQuery<VoucherClaim> query=entityManager.createQuery("select c from VoucherClaim c"+filter.where("c")+" order by c."+sortProperty+(ascending?" asc":" desc")+", c.claimId asc",VoucherClaim.class);
        filter.bind(query);
        return query.setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    /** Per status {claimCount, itemCount, amountSum} over every claim that matches the filter, not only the page. */
    public Map<String,long[]> summaryByStatus(Filter filter) {
        Query query=entityManager.createQuery("select c.status, count(c), coalesce(sum(c.itemCount),0), coalesce(sum(c.totalAmount),0) from VoucherClaim c"+filter.where("c")+" group by c.status");
        filter.bind(query);
        Map<String,long[]> result=new LinkedHashMap<>();
        for(Object row:query.getResultList()) {
            Object[] values=(Object[])row;
            result.put((String)values[0],new long[]{((Number)values[1]).longValue(),((Number)values[2]).longValue(),((Number)values[3]).longValue()});
        }
        return result;
    }
    public long countItems(Filter filter) {
        Query query=entityManager.createQuery("select count(i) from VoucherClaim c, VoucherClaimItem i"+filter.where("c")+" and i.claimId=c.claimId");
        filter.bind(query);
        return ((Number)query.getSingleResult()).longValue();
    }
    /** Item rows with their claim, newest claim first; the caller has checked the row limit. */
    public List<Object[]> exportRows(Filter filter) {
        Query query=entityManager.createQuery("select c, i from VoucherClaim c, VoucherClaimItem i"+filter.where("c")+" and i.claimId=c.claimId order by c.submittedAt desc, c.claimId asc, i.careStartAt asc, i.matchRequestId asc");
        filter.bind(query);
        @SuppressWarnings("unchecked") List<Object[]> rows=query.getResultList();
        return rows;
    }
    /** The claim with a write lock, so that decisions, payouts and the claimant's cancellation on it serialize. */
    public VoucherClaim lockClaim(String claimId){return entityManager.find(VoucherClaim.class,claimId,LockModeType.PESSIMISTIC_WRITE);}
    /** Number of administrator changes already recorded for a claim; the next audit entry takes this plus one as its revision. */
    public long auditCount(String claimId) {
        return entityManager.createQuery("select count(a) from AdminAuditLog a where a.entityType=:type and a.entityId=:id",Long.class)
            .setParameter("type",AUDIT_TYPE).setParameter("id",claimId).getSingleResult();
    }
    public void audit(AdminAuditLog log){entityManager.persist(log);entityManager.flush();}
    public void releaseUsages(String claimId) {
        entityManager.createQuery("delete from VoucherClaimUsageLock l where l.claim.claimId=:id").setParameter("id",claimId).executeUpdate();
    }
    /** All payout records of a claim, oldest first (the last one is effective). */
    public List<VoucherPayout> payouts(String claimId) {
        return entityManager.createQuery("select p from VoucherPayout p where p.claimId=:id order by p.sequenceNo",VoucherPayout.class).setParameter("id",claimId).getResultList();
    }
    public VoucherPayout payoutByKey(String claimId,String key) {
        List<VoucherPayout> rows=entityManager.createQuery("select p from VoucherPayout p where p.claimId=:id and p.requestKey=:key",VoucherPayout.class)
            .setParameter("id",claimId).setParameter("key",key).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public void insert(VoucherPayout payout){entityManager.persist(payout);entityManager.flush();}
    /** Effective (highest sequence) payout of every claim that matches the filter, keyed by claim id, for the export. */
    public Map<String,VoucherPayout> effectivePayouts(Filter filter) {
        Query query=entityManager.createQuery("select p from VoucherPayout p, VoucherClaim c"+filter.where("c")+" and p.claimId=c.claimId and p.sequenceNo=(select max(q.sequenceNo) from VoucherPayout q where q.claimId=p.claimId)");
        filter.bind(query);
        Map<String,VoucherPayout> result=new HashMap<>();
        for(Object row:query.getResultList()){VoucherPayout payout=(VoucherPayout)row;result.put(payout.getClaimId(),payout);}
        return result;
    }
    public VoucherClaim claim(String claimId){return entityManager.find(VoucherClaim.class,claimId);}
    public List<VoucherClaimItem> items(String claimId) {
        return entityManager.createQuery("select i from VoucherClaimItem i where i.claimId=:id order by i.careStartAt, i.matchRequestId",VoucherClaimItem.class).setParameter("id",claimId).getResultList();
    }
    public VoucherAccountVersion version(String versionId){return entityManager.find(VoucherAccountVersion.class,versionId);}
    public List<VoucherAccountProof> proofs(String versionId) {
        return entityManager.createQuery("select p from VoucherAccountProof p where p.versionId=:version order by p.proofNo desc",VoucherAccountProof.class)
            .setParameter("version",versionId).getResultList();
    }
}
