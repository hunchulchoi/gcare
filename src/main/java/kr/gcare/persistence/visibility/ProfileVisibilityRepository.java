package kr.gcare.persistence.visibility;
import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository public class ProfileVisibilityRepository {
 @PersistenceContext private EntityManager manager;
 public ProfileVisibilityRule current(boolean lock){return manager.find(ProfileVisibilityRule.class,"current",lock?LockModeType.PESSIMISTIC_WRITE:LockModeType.NONE);}
 public void insert(ProfileVisibilityRule rule){manager.persist(rule);}
 public void event(ProfileVisibilityEvent event){manager.persist(event);}
 public void flush(){manager.flush();}
 private Predicate[] conditions(CriteriaBuilder b,Root<ProfileVisibilityEvent> r,String query,String policy){
  List<Predicate> p=new ArrayList<>();
  if(!policy.isEmpty())p.add(b.equal(r.get("policyVersion"),policy));
  if(!query.isEmpty()){
   String escaped="%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
   p.add(b.or(b.like(b.lower(r.<String>get("actorMemberId")),escaped,'!'),b.like(b.lower(r.<String>get("policyVersion")),escaped,'!')));
  }
  return p.toArray(new Predicate[0]);
 }
 public List<ProfileVisibilityEvent> history(int page,int size,String query,String policy,String sort,boolean descending){
  CriteriaBuilder b=manager.getCriteriaBuilder();CriteriaQuery<ProfileVisibilityEvent> c=b.createQuery(ProfileVisibilityEvent.class);Root<ProfileVisibilityEvent> r=c.from(ProfileVisibilityEvent.class);
  c.select(r).where(conditions(b,r,query,policy)).orderBy(descending?b.desc(r.get(sort)):b.asc(r.get(sort)),b.asc(r.get("eventId")));
  return manager.createQuery(c).setFirstResult(page*size).setMaxResults(size).getResultList();
 }
 public long count(String query,String policy){
  CriteriaBuilder b=manager.getCriteriaBuilder();CriteriaQuery<Long> c=b.createQuery(Long.class);Root<ProfileVisibilityEvent> r=c.from(ProfileVisibilityEvent.class);
  c.select(b.count(r)).where(conditions(b,r,query,policy));return manager.createQuery(c).getSingleResult();
 }
}
