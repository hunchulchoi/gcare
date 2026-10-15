package kr.gcare.persistence.credential;

import javax.persistence.*;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class CredentialRepository {
 @PersistenceContext private EntityManager entityManager;
 public CredentialSelection selection(String owner,String type){return entityManager.find(CredentialSelection.class,new CredentialSelectionKey(owner,type));}
 public List<CredentialSelection> selections(String owner){return entityManager.createQuery("select s from CredentialSelection s where s.working.memberId=:owner",CredentialSelection.class).setParameter("owner",owner).getResultList();}
 public void insert(CredentialSelection selection){entityManager.persist(selection);}
 public void flush(){entityManager.flush();}
 public boolean hasUnreadySelection(String owner) {
  return entityManager.createQuery("select count(s) from CredentialSelection s join s.credential d where s.working.memberId=:owner"
   +" and (d.scanStatus<>:ready or d.archivedAt is not null or d.working.memberId<>:owner or d.documentType<>s.key.documentType)",Long.class)
   .setParameter("owner",owner).setParameter("ready","CLEAN").getSingleResult()>0;
 }
 public java.util.Set<CredentialDoc> selectedReferences(String owner) {
  java.util.Set<CredentialDoc> result=new java.util.LinkedHashSet<>();
  for(String id:entityManager.createQuery("select s.credentialId from CredentialSelection s where s.working.memberId=:owner and s.credentialId is not null",String.class)
    .setParameter("owner",owner).getResultList())result.add(entityManager.getReference(CredentialDoc.class,id));
  return result;
 }
 public List<String> submittedIds(String owner,String submissionId) {
  return entityManager.createQuery("select d.credentialId from CaregiverProfileRevision s join s.credentials d where s.working.memberId=:owner and s.submissionId=:id order by d.credentialId",String.class)
    .setParameter("owner",owner).setParameter("id",submissionId).getResultList();
 }
 public CredentialDoc submitted(String submissionId,String credentialId) {
  List<CredentialDoc> values=entityManager.createQuery("select d from CaregiverProfileRevision s join s.credentials d where s.submissionId=:submission and d.credentialId=:id and d.working.memberId=s.working.memberId",CredentialDoc.class)
    .setParameter("submission",submissionId).setParameter("id",credentialId).getResultList();
  return values.isEmpty()?null:values.get(0);
 }
 public List<Object[]> submittedMetadata(String owner,String submissionId) {
  return entityManager.createQuery("select d.credentialId,d.documentType,d.documentVersion,d.filename,d.mediaType,d.byteSize,d.scanStatus,d.archivedAt"
   +" from CaregiverProfileRevision s join s.credentials d where s.working.memberId=:owner and d.working.memberId=:owner and s.submissionId=:id order by d.credentialId",Object[].class)
   .setParameter("owner",owner).setParameter("id",submissionId).getResultList();
 }
 public CredentialDoc owned(String owner,String id){
  List<CredentialDoc> rows=entityManager.createQuery("select d from CredentialDoc d where d.working.memberId=:owner and d.credentialId=:id",CredentialDoc.class)
   .setParameter("owner",owner).setParameter("id",id).getResultList();return rows.isEmpty()?null:rows.get(0);
 }
 /** Internal lookup without ownership check; callers must already have authorized access to the file. */
 public CredentialDoc byId(String id){return entityManager.find(CredentialDoc.class,id);}
 public CredentialDoc request(String owner,String key) {
  List<CredentialDoc> rows=entityManager.createQuery("select d from CredentialDoc d where d.working.memberId=:owner and d.requestKey=:key",CredentialDoc.class)
   .setParameter("owner",owner).setParameter("key",key).getResultList();return rows.isEmpty()?null:rows.get(0);
 }
 public long nextVersion(String owner,String type) {
  Long max=entityManager.createQuery("select max(d.documentVersion) from CredentialDoc d where d.working.memberId=:owner and d.documentType=:type",Long.class)
   .setParameter("owner",owner).setParameter("type",type).getSingleResult();return max==null?1:Math.addExact(max,1);
 }
 public List<Object[]> metadata(String owner,String id,int page,int size) {
  TypedQuery<Object[]> query=entityManager.createQuery("select d.credentialId,d.documentType,d.documentVersion,d.filename,d.mediaType,d.byteSize,d.scanStatus,d.createdAt,d.revision,d.archivedAt"
   +" from CredentialDoc d where d.working.memberId=:owner"+(id==null?"":" and d.credentialId=:id")+" order by d.documentType,d.documentVersion desc",Object[].class).setParameter("owner",owner);
  if(id!=null)query.setParameter("id",id);return query.setFirstResult(page*size).setMaxResults(size).getResultList();
 }
 public long count(String owner) {return entityManager.createQuery("select count(d) from CredentialDoc d where d.working.memberId=:owner",Long.class).setParameter("owner",owner).getSingleResult();}
 public long count(String owner,CredentialSearch search){javax.persistence.criteria.CriteriaBuilder b=entityManager.getCriteriaBuilder();javax.persistence.criteria.CriteriaQuery<Long> query=b.createQuery(Long.class);javax.persistence.criteria.Root<CredentialDoc> root=query.from(CredentialDoc.class);query.select(b.count(root)).where(search.conditions(b,root,owner));return entityManager.createQuery(query).getSingleResult();}
 public List<Object[]> search(String owner,CredentialSearch search,int page,int size){
  javax.persistence.criteria.CriteriaBuilder b=entityManager.getCriteriaBuilder();javax.persistence.criteria.CriteriaQuery<Object[]> query=b.createQuery(Object[].class);javax.persistence.criteria.Root<CredentialDoc> r=query.from(CredentialDoc.class);
  query.multiselect(r.get("credentialId"),r.get("documentType"),r.get("documentVersion"),r.get("filename"),r.get("mediaType"),r.get("byteSize"),r.get("scanStatus"),r.get("createdAt"),r.get("revision"),r.get("archivedAt"));
  query.where(search.conditions(b,r,owner)).orderBy(search.descending?b.desc(r.get(search.sort)):b.asc(r.get(search.sort)),b.asc(r.get("credentialId")));
  return entityManager.createQuery(query).setFirstResult(page*size).setMaxResults(size).getResultList();
 }
 public void insert(CredentialDoc doc){entityManager.persist(doc);entityManager.flush();}
}
