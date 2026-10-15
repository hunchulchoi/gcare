package kr.gcare.persistence.voucher;

import java.time.LocalDate;
import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherEligibleUserRepository {
    @PersistenceContext private EntityManager entityManager;
    public VoucherEligibleUser find(String memberId,boolean lock) {
        return entityManager.find(VoucherEligibleUser.class,memberId,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
    }
    public void insert(VoucherEligibleUser user){entityManager.persist(user);}
    public void event(VoucherEligibleUserEvent event){entityManager.persist(event);}
    public void flush(){entityManager.flush();}

    /** @param status APPROVED, DELETED or empty for all; @param validOn null for no validity filter. */
    public List<VoucherEligibleUser> list(String query,String categoryCode,String status,LocalDate validOn,String sort,boolean descending,int page,int size) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();
        CriteriaQuery<VoucherEligibleUser> criteria=builder.createQuery(VoucherEligibleUser.class);
        Root<VoucherEligibleUser> root=criteria.from(VoucherEligibleUser.class);
        criteria.select(root).where(conditions(builder,root,query,categoryCode,status,validOn).toArray(new Predicate[0]));
        Path<?> order=root.get(sort);
        criteria.orderBy(descending?builder.desc(order):builder.asc(order),builder.asc(root.get("memberId")));
        return entityManager.createQuery(criteria).setFirstResult(page*size).setMaxResults(size).getResultList();
    }

    public long count(String query,String categoryCode,String status,LocalDate validOn) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();
        CriteriaQuery<Long> criteria=builder.createQuery(Long.class);
        Root<VoucherEligibleUser> root=criteria.from(VoucherEligibleUser.class);
        criteria.select(builder.count(root)).where(conditions(builder,root,query,categoryCode,status,validOn).toArray(new Predicate[0]));
        return entityManager.createQuery(criteria).getSingleResult();
    }

    private List<Predicate> conditions(CriteriaBuilder builder,Root<VoucherEligibleUser> root,String query,String categoryCode,String status,LocalDate validOn) {
        List<Predicate> filters=new ArrayList<>();
        if(query!=null&&!query.isEmpty()){
            String pattern="%"+query.toLowerCase(Locale.ROOT).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
            filters.add(builder.like(builder.lower(root.<String>get("memberId")),pattern,'\\'));
        }
        if(categoryCode!=null&&!categoryCode.isEmpty()) filters.add(builder.equal(root.get("categoryCode"),categoryCode));
        if(status!=null&&!status.isEmpty()) filters.add(builder.equal(root.get("eligibilityStatus"),status));
        if(validOn!=null){
            Path<LocalDate> from=root.get("validFrom"),to=root.get("validTo");
            filters.add(builder.or(builder.isNull(from),builder.lessThanOrEqualTo(from,validOn)));
            filters.add(builder.or(builder.isNull(to),builder.greaterThanOrEqualTo(to,validOn)));
        }
        return filters;
    }
}
