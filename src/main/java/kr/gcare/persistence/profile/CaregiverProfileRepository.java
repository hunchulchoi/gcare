package kr.gcare.persistence.profile;

import javax.persistence.*;
import java.util.List;
import java.util.ArrayList;
import java.util.Locale;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class CaregiverProfileRepository {
    @PersistenceContext private EntityManager entityManager;
    public CaregiverProfileWorking find(String owner,boolean lock) {
        return entityManager.find(CaregiverProfileWorking.class,owner,lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);
    }
    public void insert(CaregiverProfileWorking working) { entityManager.persist(working); }
    public void insert(CaregiverProfileRevision submission) { entityManager.persist(submission); }
    public CaregiverProfileRevision submission(String owner,String id) {
        return first(entityManager.createQuery("select s from CaregiverProfileRevision s where s.working.memberId=:owner and s.submissionId=:id",CaregiverProfileRevision.class)
            .setParameter("owner",owner).setParameter("id",id));
    }
    public CaregiverProfileRevision administrativeSubmission(String id) {
        return entityManager.find(CaregiverProfileRevision.class,id);
    }
    public long administrativeCount(AdminSubmissionSearch search) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<Long> query=builder.createQuery(Long.class);
        Root<CaregiverProfileRevision> root=query.from(CaregiverProfileRevision.class);
        query.select(builder.count(root)).where(search.conditions(builder,root));return entityManager.createQuery(query).getSingleResult();
    }
    public List<Object[]> administrativeHistory(AdminSubmissionSearch search,int page,int size) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> query=builder.createQuery(Object[].class);
        Root<CaregiverProfileRevision> root=query.from(CaregiverProfileRevision.class);
        query.multiselect(root.get("submissionId"),root.get("working").get("memberId"),root.get("submissionNo"),
            root.get("sourceRevision"),root.get("policyVersion"),root.get("submittedAt")).where(search.conditions(builder,root));
        Path<?> order="memberId".equals(search.sort)?root.get("working").get("memberId"):root.get(search.sort);
        query.orderBy(search.descending?builder.desc(order):builder.asc(order),builder.asc(root.get("submissionId")));
        return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public CaregiverProfileRevision request(String owner,String key) {
        return first(entityManager.createQuery("select s from CaregiverProfileRevision s where s.working.memberId=:owner and s.requestKey=:key",CaregiverProfileRevision.class)
            .setParameter("owner",owner).setParameter("key",key));
    }
    public CaregiverProfileRevision source(String owner,long revision) {
        return first(entityManager.createQuery("select s from CaregiverProfileRevision s where s.working.memberId=:owner and s.sourceRevision=:revision",CaregiverProfileRevision.class)
            .setParameter("owner",owner).setParameter("revision",revision));
    }
    public long nextNumber(String owner) {
        Long max=entityManager.createQuery("select max(s.submissionNo) from CaregiverProfileRevision s where s.working.memberId=:owner",Long.class)
            .setParameter("owner",owner).getSingleResult();return max==null?1:Math.addExact(max,1);
    }
    public long count(String owner,ProfileSubmissionSearch search) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<Long> query=builder.createQuery(Long.class);
        Root<CaregiverProfileRevision> root=query.from(CaregiverProfileRevision.class);
        query.select(builder.count(root)).where(conditions(builder,root,owner,search));return entityManager.createQuery(query).getSingleResult();
    }
    public List<CaregiverProfileRevision> history(String owner,ProfileSubmissionSearch search,int page,int size) {
        CriteriaBuilder builder=entityManager.getCriteriaBuilder();CriteriaQuery<CaregiverProfileRevision> query=builder.createQuery(CaregiverProfileRevision.class);
        Root<CaregiverProfileRevision> root=query.from(CaregiverProfileRevision.class);
        query.select(root).where(conditions(builder,root,owner,search));
        query.orderBy(search.descending?builder.desc(root.get(search.sort)):builder.asc(root.get(search.sort)),builder.desc(root.get("submissionNo")));
        return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    private Predicate[] conditions(CriteriaBuilder builder,Root<CaregiverProfileRevision> root,String owner,ProfileSubmissionSearch search) {
        List<Predicate> result=new ArrayList<>();result.add(builder.equal(root.get("working").get("memberId"),owner));
        if(!search.policyVersion.isEmpty())result.add(builder.equal(root.get("policyVersion"),search.policyVersion));
        if(search.sourceRevision!=null)result.add(builder.equal(root.get("sourceRevision"),search.sourceRevision));
        if(!search.query.isEmpty()) {
            if(search.query.matches("[0-9]+")) {
                try { result.add(builder.equal(root.get("submissionNo"),Long.parseLong(search.query))); }
                catch(NumberFormatException ignored) { result.add(builder.disjunction()); }
                return result.toArray(new Predicate[0]);
            }
            String escaped=search.query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_");
            Predicate text=builder.or(builder.like(builder.lower(root.get("policyVersion")),"%"+escaped+"%",'!'),
                builder.like(builder.lower(root.get("submissionId")),"%"+escaped+"%",'!'));
            result.add(text);
        }
        return result.toArray(new Predicate[0]);
    }
    private CaregiverProfileRevision first(TypedQuery<CaregiverProfileRevision> query) {
        List<CaregiverProfileRevision> rows=query.getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public void flush() { entityManager.flush(); }
}
