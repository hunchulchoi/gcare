package kr.gcare.persistence.voucher;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

/** Administrator reads of voucher claims (ICARE-40). The list, its summary and the export share one where clause builder. */
@Repository
public class AdminVoucherClaimRepository {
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
    /** {claimCount, itemCount, amountSum} over every claim that matches the filter, not only the page. */
    public long[] summary(Filter filter) {
        Query query=entityManager.createQuery("select count(c), coalesce(sum(c.itemCount),0), coalesce(sum(c.totalAmount),0) from VoucherClaim c"+filter.where("c"));
        filter.bind(query);
        Object[] row=(Object[])query.getSingleResult();
        return new long[]{((Number)row[0]).longValue(),((Number)row[1]).longValue(),((Number)row[2]).longValue()};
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
