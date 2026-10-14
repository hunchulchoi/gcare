package kr.gcare.persistence.review;

import java.util.List;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewCategoryRepository {
    @PersistenceContext private EntityManager entityManager;
    public ReviewCategoryDef find(String code,boolean lock) {
        return entityManager.find(ReviewCategoryDef.class,code,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
    }
    public void insert(ReviewCategoryDef category){entityManager.persist(category);}
    public void event(ReviewCategoryEvent event){entityManager.persist(event);}
    public ReviewCategoryPublication publication(String code){
        List<ReviewCategoryPublication> rows=entityManager.createQuery("select p from ReviewCategoryPublication p where p.category.code=:code order by p.appliedRevision desc",ReviewCategoryPublication.class)
            .setParameter("code",code).setMaxResults(1).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public ReviewCategoryPublication publication(String code,long revision){
        List<ReviewCategoryPublication> rows=entityManager.createQuery("select p from ReviewCategoryPublication p where p.category.code=:code and p.sourceRevision=:revision",ReviewCategoryPublication.class)
            .setParameter("code",code).setParameter("revision",revision).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public ReviewCategoryPublication publication(String code,String id){
        List<ReviewCategoryPublication> rows=entityManager.createQuery("select p from ReviewCategoryPublication p where p.category.code=:code and p.publicationId=:id",ReviewCategoryPublication.class)
            .setParameter("code",code).setParameter("id",id).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public void insert(ReviewCategoryPublication publication){entityManager.persist(publication);}
    public void flush(){entityManager.flush();}
    public <T> List<T> list(Class<T> type,ReviewCategorySearch search,String code,int page,int size) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<T> query=b.createQuery(type);Root<T> r=query.from(type);
        query.select(r).where(search.conditions(b,r,code));
        query.orderBy(search.descending?b.desc(r.get(search.sort)):b.asc(r.get(search.sort)),b.asc(r.get(type==ReviewCategoryDef.class?"code":"eventId")));
        return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(Class<?> type,ReviewCategorySearch search,String code) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> query=b.createQuery(Long.class);Root<?> r=query.from(type);
        query.select(b.count(r)).where(search.conditions(b,r,code));return entityManager.createQuery(query).getSingleResult();
    }
}
