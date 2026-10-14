package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class AdminMatchRequestRepository {
    @PersistenceContext private EntityManager entityManager;
    public List<Object[]> list(String status,Long from,Long to,String sort,boolean descending,int page,int size) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> query=builder.createQuery(Object[].class);
        Root<MatchRequest> root=query.from(MatchRequest.class);
        // Scalar projection excludes snapshot payloads, addresses, child details and audit evidence.
        query.multiselect(root.get("matchRequestId"),root.get("snapshot").get("demandSnapshotId"),root.get("memberId"),
            root.get("caregiverId"),root.get("status"),root.get("careStartAt"),root.get("careEndAt"),root.get("createdAt"),
            root.get("demand").get("demandId"),root.get("updatedAt"),root.get("cancelCause"));
        query.where(conditions(builder,root,status,from,to));
        query.orderBy(descending?builder.desc(root.get(sort)):builder.asc(root.get(sort)),builder.desc(root.get("matchRequestId")));
        return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(String status,Long from,Long to) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<Long> query=builder.createQuery(Long.class);
        Root<MatchRequest> root=query.from(MatchRequest.class);
        query.select(builder.count(root)).where(conditions(builder,root,status,from,to));
        return entityManager.createQuery(query).getSingleResult();
    }
    private Predicate[] conditions(CriteriaBuilder builder,Root<MatchRequest> root,String status,Long from,Long to) {
        List<Predicate> filters=new ArrayList<>();
        if(!status.isEmpty())filters.add(builder.equal(root.get("status"),status));
        if(from!=null)filters.add(builder.greaterThan(root.<Long>get("careEndAt"),from));
        if(to!=null)filters.add(builder.lessThan(root.<Long>get("careStartAt"),to));
        return filters.toArray(new Predicate[0]);
    }
}
