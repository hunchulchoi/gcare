package kr.gcare.persistence.voucher;

import java.util.List;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherAmountRuleRepository {
    @PersistenceContext private EntityManager entityManager;

    public VoucherAmountRule find(String amountRuleId,boolean lock) {
        return entityManager.find(VoucherAmountRule.class,amountRuleId,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
    }

    public void insert(VoucherAmountRule rule){entityManager.persist(rule);}

    public void flush(){entityManager.flush();}

    public int nextVersion(String categoryCode) {
        Integer max=entityManager.createQuery(
            "select max(r.amountVersion) from VoucherAmountRule r where r.categoryCode=:code",Integer.class)
            .setParameter("code",categoryCode).getSingleResult();
        return max==null?1:max+1;
    }

    public List<VoucherAmountRule> list(String categoryCode,String status,int page,int size) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();
        CriteriaQuery<VoucherAmountRule> query=b.createQuery(VoucherAmountRule.class);
        Root<VoucherAmountRule> r=query.from(VoucherAmountRule.class);
        query.select(r).where(conditions(b,r,categoryCode,status));
        query.orderBy(b.desc(r.get("amountVersion")),b.asc(r.get("amountRuleId")));
        return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
    }

    public long count(String categoryCode,String status) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();
        CriteriaQuery<Long> query=b.createQuery(Long.class);
        Root<VoucherAmountRule> r=query.from(VoucherAmountRule.class);
        query.select(b.count(r)).where(conditions(b,r,categoryCode,status));
        return entityManager.createQuery(query).getSingleResult();
    }

    private Predicate[] conditions(CriteriaBuilder b,Root<VoucherAmountRule> r,String categoryCode,String status) {
        Predicate byCode=b.equal(r.get("categoryCode"),categoryCode);
        if("ALL".equals(status)) return new Predicate[]{byCode};
        if("ARCHIVED".equals(status)) return new Predicate[]{byCode,b.isNotNull(r.get("archivedAt"))};
        return new Predicate[]{byCode,b.isNull(r.get("archivedAt"))};
    }
}
