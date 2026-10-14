package kr.gcare.persistence.directory;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

@Repository
public class AdminMemberDirectoryRepository {
    @PersistenceContext private EntityManager entityManager;
    public List<Object[]> caregivers(String query,String sort,boolean descending,int page,int size) {
        return entityManager.createQuery("select p.memberId,p.profileId,p.revision,p.updatedAt from CaregiverProfileWorking p "
            +"where lower(p.memberId) like :query escape '!' order by p."+sort+(descending?" desc":" asc")+",p.memberId asc",Object[].class)
            .setParameter("query",pattern(query)).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long caregiverCount(String query) {
        return entityManager.createQuery("select count(p) from CaregiverProfileWorking p where lower(p.memberId) like :query escape '!'",Long.class)
            .setParameter("query",pattern(query)).getSingleResult();
    }
    public List<Object[]> submissions(Collection<String> owners) {
        if(owners.isEmpty())return Collections.emptyList();
        return entityManager.createQuery("select s.working.memberId,count(s),max(s.submittedAt) from CaregiverProfileRevision s "
            +"where s.working.memberId in :owners group by s.working.memberId",Object[].class).setParameter("owners",owners).getResultList();
    }
    public List<Object[]> careUsers(String query,String sort,boolean descending,int page,int size) {
        String order="updatedAt".equals(sort)?"max(d.updatedAt)":"d.memberId";
        return entityManager.createQuery("select d.memberId,count(d),sum(case when d.archivedAt is null then 1 else 0 end),max(d.updatedAt) "
            +"from CareDemand d where lower(d.memberId) like :query escape '!' group by d.memberId order by "+order
            +(descending?" desc":" asc")+",d.memberId asc",Object[].class)
            .setParameter("query",pattern(query)).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long careUserCount(String query) {
        return entityManager.createQuery("select count(distinct d.memberId) from CareDemand d where lower(d.memberId) like :query escape '!'",Long.class)
            .setParameter("query",pattern(query)).getSingleResult();
    }
    public List<Object[]> children(Collection<String> owners) {
        if(owners.isEmpty())return Collections.emptyList();
        return entityManager.createQuery("select c.memberId,count(c),sum(case when c.archivedAt is null then 1 else 0 end) "
            +"from Child c where c.memberId in :owners group by c.memberId",Object[].class).setParameter("owners",owners).getResultList();
    }
    private String pattern(String query){return "%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";}
}
