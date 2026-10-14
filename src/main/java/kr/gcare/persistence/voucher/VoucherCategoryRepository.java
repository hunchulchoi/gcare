package kr.gcare.persistence.voucher;

import java.util.List;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherCategoryRepository {
    @PersistenceContext private EntityManager entityManager;
    public VoucherCategory find(String code,boolean lock) {
        return entityManager.find(VoucherCategory.class,code,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
    }
    public void insert(VoucherCategory category){entityManager.persist(category);}
    public void event(VoucherCategoryEvent event){entityManager.persist(event);}
    public void flush(){entityManager.flush();}
    public <T> List<T> list(Class<T> type,VoucherCategorySearch search,String code,int page,int size) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<T> query=b.createQuery(type);Root<T> r=query.from(type);
        query.select(r).where(search.conditions(b,r,code));
        query.orderBy(search.descending?b.desc(r.get(search.sort)):b.asc(r.get(search.sort)),b.asc(r.get(type==VoucherCategory.class?"code":"eventId")));
        return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(Class<?> type,VoucherCategorySearch search,String code) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> query=b.createQuery(Long.class);Root<?> r=query.from(type);
        query.select(b.count(r)).where(search.conditions(b,r,code));return entityManager.createQuery(query).getSingleResult();
    }
}
