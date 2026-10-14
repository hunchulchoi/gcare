package kr.gcare.persistence.notification;

import java.util.*;
import javax.persistence.*;
import javax.persistence.criteria.*;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationTemplateRepository {
    @PersistenceContext private EntityManager entityManager;
    public NotificationTemplateDraft find(String code,int version,boolean lock) {
        TypedQuery<NotificationTemplateDraft> q=entityManager.createQuery("select t from NotificationTemplateDraft t where t.templateCode=:code and t.templateVersion=:version",NotificationTemplateDraft.class)
            .setParameter("code",code).setParameter("version",version);if(lock)q.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        List<NotificationTemplateDraft> rows=q.getResultList();return rows.isEmpty()?null:rows.get(0);
    }
    public boolean exists(String code,int version){return entityManager.createQuery("select count(t) from NotificationTemplateDraft t where t.templateCode=:code and t.templateVersion=:version",Long.class).setParameter("code",code).setParameter("version",version).getSingleResult()>0;}
    public void insert(NotificationTemplateDraft t){entityManager.persist(t);}
    public void snapshot(NotificationTemplateSnapshot s){entityManager.persist(s);entityManager.flush();}
    public void flush(){entityManager.flush();}
    private Predicate[] conditions(CriteriaBuilder b,Root<?> r,boolean history,String code,int version,String query,String channel,String status) {
        List<Predicate> c=new ArrayList<>();
        if(history){c.add(b.equal(r.get("template").get("templateCode"),code));c.add(b.equal(r.get("template").get("templateVersion"),version));}
        if(!channel.isEmpty())c.add(b.equal(r.get("channel"),channel));
        if(!"ALL".equals(status))c.add(history?b.equal(r.get("status"),status):"DRAFT".equals(status)?b.isNull(r.get("archivedAt")):b.isNotNull(r.get("archivedAt")));
        if(!query.isEmpty()) {
            String p="%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            c.add(b.or(b.like(b.lower(r.get("name")),p,'!'),b.like(b.lower(history?r.get("actorMemberId"):r.get("templateCode")),p,'!')));
        }
        return c.toArray(new Predicate[0]);
    }
    public List<Object[]> metadata(boolean history,String code,int version,String query,String channel,String status,String sort,boolean desc,int page,int size) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Object[]> q=b.createQuery(Object[].class);Root<?> r=history?q.from(NotificationTemplateSnapshot.class):q.from(NotificationTemplateDraft.class);
        if(history)q.multiselect(r.get("snapshotId"),r.get("sourceRevision"),r.get("name"),r.get("channel"),r.get("eventKind"),r.get("status"),r.get("action"),r.get("actorMemberId"),r.get("changedAt"));
        else q.multiselect(r.get("templateId"),r.get("templateCode"),r.get("templateVersion"),r.get("name"),r.get("channel"),r.get("eventKind"),r.get("revision"),r.get("updatedAt"),r.get("archivedAt"));
        q.where(conditions(b,r,history,code,version,query,channel,status)).orderBy(desc?b.desc(r.get(sort)):b.asc(r.get(sort)),b.asc(r.get(history?"snapshotId":"templateId")));
        return entityManager.createQuery(q).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(boolean history,String code,int version,String query,String channel,String status) {
        CriteriaBuilder b=entityManager.getCriteriaBuilder();CriteriaQuery<Long> q=b.createQuery(Long.class);Root<?> r=history?q.from(NotificationTemplateSnapshot.class):q.from(NotificationTemplateDraft.class);
        q.select(b.count(r)).where(conditions(b,r,history,code,version,query,channel,status));return entityManager.createQuery(q).getSingleResult();
    }
    public NotificationTemplateSnapshot snapshot(String code,int version,String id) {
        List<NotificationTemplateSnapshot> rows=entityManager.createQuery("select s from NotificationTemplateSnapshot s where s.template.templateCode=:code and s.template.templateVersion=:version and s.snapshotId=:id",NotificationTemplateSnapshot.class)
            .setParameter("code",code).setParameter("version",version).setParameter("id",id).getResultList();return rows.isEmpty()?null:rows.get(0);
    }
}
