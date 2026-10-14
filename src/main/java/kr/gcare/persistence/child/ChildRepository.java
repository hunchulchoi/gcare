package kr.gcare.persistence.child;

import java.util.List;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class ChildRepository {
    @PersistenceContext private EntityManager entityManager;
    public Child findOwned(String childId, String memberId, boolean archived, boolean lock) {
        TypedQuery<Child> query = entityManager.createQuery("select c from Child c where c.childId=:childId "
            + "and c.memberId=:memberId" + (archived ? "" : " and c.archivedAt is null"), Child.class)
            .setParameter("childId", childId).setParameter("memberId", memberId);
        if (lock) query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        List<Child> rows = query.getResultList();
        return rows.isEmpty() ? null : rows.get(0);
    }
    public Child findCreateRequest(String memberId, String key) {
        List<Child> rows = entityManager.createQuery("select c from Child c where c.memberId=:memberId "
            + "and c.createRequestKey=:key", Child.class).setParameter("memberId", memberId)
            .setParameter("key", key).setLockMode(LockModeType.OPTIMISTIC).getResultList();
        return rows.isEmpty() ? null : rows.get(0);
    }
    public List<Child> list(String memberId) {
        return entityManager.createQuery("select c from Child c where c.memberId=:memberId "
            + "and c.archivedAt is null order by c.createdAt,c.childId", Child.class)
            .setParameter("memberId", memberId).getResultList();
    }
    public void insert(Child child) { entityManager.persist(child); }
    public boolean hasActiveDemand(String childId) {
        return entityManager.createQuery("select count(d) from CareDemand d join d.children c "
            + "where c.childId=:childId and d.archivedAt is null", Long.class)
            .setParameter("childId", childId).getSingleResult() > 0;
    }
    public void flush() { entityManager.flush(); }
}
