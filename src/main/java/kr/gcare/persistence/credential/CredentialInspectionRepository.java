package kr.gcare.persistence.credential;

import java.util.List;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class CredentialInspectionRepository {
 @PersistenceContext private EntityManager entityManager;
 public CredentialInspection request(String owner,String key){return first(entityManager.createQuery("select i from CredentialInspection i where i.memberId=:owner and i.requestKey=:key",CredentialInspection.class).setParameter("owner",owner).setParameter("key",key));}
 public CredentialInspection owned(String owner,String id){return first(entityManager.createQuery("select i from CredentialInspection i where i.memberId=:owner and i.inspectionId=:id",CredentialInspection.class).setParameter("owner",owner).setParameter("id",id).setLockMode(LockModeType.PESSIMISTIC_WRITE));}
 public List<CredentialInspection> list(String owner,String doc,int page,int size,InspectionSearch search){return search.bind(entityManager.createQuery("select i from CredentialInspection i where i.memberId=:owner and i.credentialId=:doc"+search.conditions()+" order by i."+search.sort+(search.descending?" desc":" asc")+",i.inspectionId asc",CredentialInspection.class).setParameter("owner",owner).setParameter("doc",doc)).setFirstResult(page*size).setMaxResults(size).getResultList();}
 public long count(String owner,String doc,InspectionSearch search){return search.bind(entityManager.createQuery("select count(i) from CredentialInspection i where i.memberId=:owner and i.credentialId=:doc"+search.conditions(),Long.class).setParameter("owner",owner).setParameter("doc",doc)).getSingleResult();}
 private CredentialInspection first(TypedQuery<CredentialInspection> query){List<CredentialInspection> values=query.getResultList();return values.isEmpty()?null:values.get(0);}
 public List<CredentialInspection> unfinished(String owner,String credentialId){return entityManager.createQuery("select i from CredentialInspection i where i.memberId=:owner and i.credentialId=:doc and i.finishedAt is null order by i.startedAt asc,i.inspectionId asc",CredentialInspection.class).setParameter("owner",owner).setParameter("doc",credentialId).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();}
 public void insert(CredentialInspection value){entityManager.persist(value);entityManager.flush();}
 public void flush(){entityManager.flush();}
}
