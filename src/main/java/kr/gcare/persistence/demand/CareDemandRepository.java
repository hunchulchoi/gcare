package kr.gcare.persistence.demand;

import java.util.List;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class CareDemandRepository {
    @PersistenceContext private EntityManager entityManager;
    public CareDemand findOwned(String id,String owner,boolean archived,boolean lock) {
        TypedQuery<CareDemand> q=entityManager.createQuery("select d from CareDemand d where d.demandId=:id and d.memberId=:owner"
            +(archived?"":" and d.archivedAt is null"),CareDemand.class).setParameter("id",id).setParameter("owner",owner);
        if(lock)q.setLockMode(LockModeType.OPTIMISTIC);List<CareDemand> rows=q.getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public CareDemand findCreateRequest(String owner,String key) {
        List<CareDemand> rows=entityManager.createQuery("select d from CareDemand d where d.memberId=:owner and d.createRequestKey=:key",CareDemand.class)
            .setParameter("owner",owner).setParameter("key",key).setLockMode(LockModeType.OPTIMISTIC).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public List<CareDemand> list(String owner) {
        return entityManager.createQuery("select d from CareDemand d where d.memberId=:owner and d.archivedAt is null order by d.createdAt,d.demandId",CareDemand.class)
            .setParameter("owner",owner).getResultList();
    }
    public void insert(CareDemand demand){entityManager.persist(demand);}
    public long nextSnapshotNo(String demandId) {
        Long last=entityManager.createQuery("select max(s.snapshotNo) from CareDemandSnapshot s where s.demand.demandId=:id",Long.class)
            .setParameter("id",demandId).getSingleResult();
        return last==null?1:Math.addExact(last,1);
    }
    public void insertSnapshot(CareDemandSnapshot snapshot,List<DemandChildSnapshot> children) {
        entityManager.persist(snapshot);for(DemandChildSnapshot child:children)entityManager.persist(child);
    }
    public long countSnapshots(String demandId,String owner) {
        return entityManager.createQuery("select count(s) from CareDemandSnapshot s where s.demand.demandId=:id and s.memberId=:owner",Long.class)
            .setParameter("id",demandId).setParameter("owner",owner).getSingleResult();
    }
    public List<Object[]> snapshots(String demandId,String owner,int page,int size) {
        return entityManager.createQuery("select s.demandSnapshotId,s.snapshotNo,s.capturedAt,s.conditionPayload from CareDemandSnapshot s"
            +" where s.demand.demandId=:id and s.memberId=:owner order by s.snapshotNo desc",Object[].class)
            .setParameter("id",demandId).setParameter("owner",owner).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public List<Object[]> snapshot(String demandId,String owner,String snapshotId) {
        return entityManager.createQuery("select s.demandSnapshotId,s.snapshotNo,s.capturedAt,s.conditionPayload from CareDemandSnapshot s"
            +" where s.demand.demandId=:id and s.memberId=:owner and s.demandSnapshotId=:snapshot",Object[].class)
            .setParameter("id",demandId).setParameter("owner",owner).setParameter("snapshot",snapshotId).getResultList();
    }
    public List<Object[]> snapshotChildCounts(List<String> ids) {
        if(ids.isEmpty())return java.util.Collections.emptyList();
        return entityManager.createQuery("select c.demandSnapshot.demandSnapshotId,count(c) from DemandChildSnapshot c"
            +" where c.demandSnapshot.demandSnapshotId in :ids group by c.demandSnapshot.demandSnapshotId",Object[].class)
            .setParameter("ids",ids).getResultList();
    }
    public List<Object[]> snapshotChildren(String snapshotId) {
        return entityManager.createQuery("select c.childId,c.childPayload from DemandChildSnapshot c"
            +" where c.demandSnapshot.demandSnapshotId=:id order by c.childId",Object[].class).setParameter("id",snapshotId).getResultList();
    }
    public void flush(){entityManager.flush();}
}
