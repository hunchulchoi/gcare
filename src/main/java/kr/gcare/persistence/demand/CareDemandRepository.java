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
    public long countSnapshots(String demandId,String owner,Long number,java.util.Date from,java.util.Date to) {
        return bindSnapshotFilters(entityManager.createQuery("select count(s) from CareDemandSnapshot s"+snapshotFilters(number,from,to),Long.class),
            demandId,owner,number,from,to).getSingleResult();
    }
    public List<Object[]> snapshots(String demandId,String owner,Long number,java.util.Date from,java.util.Date to,
            String sort,boolean descending,int page,int size) {
        String order=("capturedAt".equals(sort)?"s.capturedAt":"s.snapshotNo")+(descending?" desc":" asc");
        return bindSnapshotFilters(entityManager.createQuery("select s.demandSnapshotId,s.snapshotNo,s.capturedAt,s.conditionPayload from CareDemandSnapshot s"
            +snapshotFilters(number,from,to)+" order by "+order+",s.snapshotNo"+(descending?" desc":" asc"),Object[].class),demandId,owner,number,from,to)
            .setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    private static String snapshotFilters(Long number,java.util.Date from,java.util.Date to) {
        return " where s.demand.demandId=:id and s.memberId=:owner"+(number==null?"":" and s.snapshotNo=:number")
            +(from==null?"":" and s.capturedAt>=:capturedFrom")+(to==null?"":" and s.capturedAt<:capturedTo");
    }
    private static <T> TypedQuery<T> bindSnapshotFilters(TypedQuery<T> query,String demandId,String owner,Long number,java.util.Date from,java.util.Date to) {
        query.setParameter("id",demandId).setParameter("owner",owner);
        if(number!=null)query.setParameter("number",number);
        if(from!=null)query.setParameter("capturedFrom",from,TemporalType.TIMESTAMP);
        if(to!=null)query.setParameter("capturedTo",to,TemporalType.TIMESTAMP);
        return query;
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
