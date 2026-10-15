package kr.gcare.persistence.match;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

/** Read-only admin join of ended confirmed matches with activity reports and satisfaction reviews. Review text is never selected. */
@Repository
public class AdminActivityReviewRepository {
    @PersistenceContext private EntityManager entityManager;

    public List<Object[]> matches(long now,String activityReport,String review,boolean mismatch,Long from,Long to,String prefix,String sort,boolean descending,int page,int size) {
        String order="m."+sort+(descending?" desc":" asc")+", m.matchRequestId desc";
        TypedQuery<Object[]> query=entityManager.createQuery("select m.matchRequestId, m.memberId, m.caregiverId, m.careStartAt, m.careEndAt from MatchRequest m where "
            +where(activityReport,review,mismatch,from,to,prefix)+" order by "+order,Object[].class);
        bind(query,now,from,to,prefix);
        return query.setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(long now,String activityReport,String review,boolean mismatch,Long from,Long to,String prefix) {
        TypedQuery<Long> query=entityManager.createQuery("select count(m) from MatchRequest m where "+where(activityReport,review,mismatch,from,to,prefix),Long.class);
        bind(query,now,from,to,prefix);
        return query.getSingleResult();
    }
    public List<Object[]> reports(Collection<String> ids) {
        if(ids.isEmpty())return Collections.emptyList();
        return entityManager.createQuery("select a.matchRequestId, a.activityFlag, a.inactiveReasonCode, a.reportedAt from ActivityReport a where a.matchRequestId in :ids",Object[].class)
            .setParameter("ids",ids).getResultList();
    }
    public List<Object[]> reviews(Collection<String> ids) {
        if(ids.isEmpty())return Collections.emptyList();
        return entityManager.createQuery("select r.matchRequestId, r.usageFlag, r.unusedReasonCode, r.score, r.completed, r.reviewedAt from SatisfactionReview r where r.matchRequestId in :ids",Object[].class)
            .setParameter("ids",ids).getResultList();
    }
    // Fragments are fixed literals; every caller-supplied value is a bound parameter. sort is whitelisted by the service.
    private String where(String activityReport,String review,boolean mismatch,Long from,Long to,String prefix) {
        StringBuilder jpql=new StringBuilder("m.status = 'CONFIRMED' and m.careEndAt <= :now");
        if(from!=null)jpql.append(" and m.careEndAt >= :from");
        if(to!=null)jpql.append(" and m.careEndAt < :to");
        if(prefix!=null)jpql.append(" and (m.memberId like :prefix escape '!' or m.caregiverId like :prefix escape '!')");
        jpql.append(existence("ActivityReport a where a.matchRequestId = m.matchRequestId",activityReport));
        jpql.append(existence("SatisfactionReview r where r.matchRequestId = m.matchRequestId",review));
        if(mismatch)jpql.append(" and exists (select 1 from ActivityReport a, SatisfactionReview r where a.matchRequestId = m.matchRequestId and r.matchRequestId = m.matchRequestId"
            +" and ((a.activityFlag = 'INACTIVE' and r.usageFlag = 'USED') or (a.activityFlag = 'ACTIVE' and r.usageFlag = 'UNUSED')))");
        return jpql.toString();
    }
    private String existence(String subquery,String mode) {
        return mode.isEmpty()?"":" and "+("MISSING".equals(mode)?"not exists":"exists")+" (select 1 from "+subquery+")";
    }
    private void bind(Query query,long now,Long from,Long to,String prefix) {
        query.setParameter("now",now);
        if(from!=null)query.setParameter("from",from);
        if(to!=null)query.setParameter("to",to);
        if(prefix!=null)query.setParameter("prefix",prefix);
    }
}
