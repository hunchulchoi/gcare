package kr.gcare.persistence.notification;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

/**
 * Read-only admin queries over dispatches and attempts. Standard JPQL only; every caller value is a bound parameter and the sort column is
 * whitelisted by the service. No contact number or message body exists in these tables, so none can be selected.
 */
@Repository
public class NotificationDispatchHistoryRepository {
    /** Optional filters; null means not applied. {@code keyPrefix} is already escaped with '!'. */
    public static final class Filter { public String status,channel,eventKind,recipientMemberId,keyPrefix;public Long createdFrom,createdTo; }
    private static final String COLUMNS="select d.dispatchId, e.eventId, e.businessSendKey, e.eventKind, d.channel, d.recipientMemberId, d.status, d.attemptCount, "
        +"d.nextAttemptAt, d.lastResultCode, d.lastResultMessage, d.createdAt, d.updatedAt, fb.dispatchId from NotificationDispatch d join d.event e left join d.fallbackOf fb";
    private static final String FROM=" from NotificationDispatch d join d.event e";
    @PersistenceContext private EntityManager entityManager;

    public List<Object[]> list(Filter f,String sort,boolean descending,int page,int size) {
        TypedQuery<Object[]> query=entityManager.createQuery(COLUMNS+where(f)+" order by d."+sort+(descending?" desc":" asc")+", d.dispatchId desc",Object[].class);
        bind(query,f);return query.setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long count(Filter f) {
        TypedQuery<Long> query=entityManager.createQuery("select count(d)"+FROM+where(f),Long.class);bind(query,f);return query.getSingleResult();
    }
    /** Dispatch-level group counts. The expressions are fixed literals chosen by the service, never caller input. */
    public List<Object[]> countBy(Filter f,String firstExpression,String secondExpression) {
        TypedQuery<Object[]> query=entityManager.createQuery("select "+firstExpression+", "+(secondExpression==null?"'*'":secondExpression)+", count(d)"+FROM+where(f)
            +" group by "+firstExpression+(secondExpression==null?"":", "+secondExpression),Object[].class);bind(query,f);return query.getResultList();
    }
    /** Attempt-level counts for the dispatches matching the same filter. */
    public List<Object[]> attemptCounts(Filter f) {
        TypedQuery<Object[]> query=entityManager.createQuery("select a.result, count(a) from NotificationDispatchAttempt a where a.dispatch.dispatchId in (select d.dispatchId"
            +FROM+where(f)+") group by a.result",Object[].class);
        bind(query,f);return query.getResultList();
    }
    public List<Object[]> detail(String dispatchId) {
        return entityManager.createQuery(COLUMNS+" where d.dispatchId=:id",Object[].class).setParameter("id",dispatchId).getResultList();
    }
    public List<Object[]> attempts(String dispatchId) {
        return entityManager.createQuery("select a.attemptId, a.attemptNo, a.parentAttemptId, a.result, a.resultCode, a.resultMessage, a.vendorRef, a.requestedAt, a.finishedAt "
            +"from NotificationDispatchAttempt a where a.dispatch.dispatchId=:id order by a.attemptNo asc",Object[].class).setParameter("id",dispatchId).getResultList();
    }
    public List<Object[]> fallbacksOf(String dispatchId) {
        return entityManager.createQuery("select d.dispatchId, d.channel, d.status from NotificationDispatch d where d.fallbackOf.dispatchId=:id order by d.createdAt asc, d.dispatchId",Object[].class)
            .setParameter("id",dispatchId).getResultList();
    }

    private String where(Filter f) {
        StringBuilder jpql=new StringBuilder(" where 1=1");
        if(f.status!=null)jpql.append(" and d.status=:status");
        if(f.channel!=null)jpql.append(" and d.channel=:channel");
        if(f.eventKind!=null)jpql.append(" and e.eventKind=:eventKind");
        if(f.recipientMemberId!=null)jpql.append(" and d.recipientMemberId=:recipient");
        if(f.keyPrefix!=null)jpql.append(" and e.businessSendKey like :prefix escape '!'");
        if(f.createdFrom!=null)jpql.append(" and d.createdAt>=:from");
        if(f.createdTo!=null)jpql.append(" and d.createdAt<:to");
        return jpql.toString();
    }
    private void bind(Query query,Filter f) {
        if(f.status!=null)query.setParameter("status",f.status);
        if(f.channel!=null)query.setParameter("channel",f.channel);
        if(f.eventKind!=null)query.setParameter("eventKind",f.eventKind);
        if(f.recipientMemberId!=null)query.setParameter("recipient",f.recipientMemberId);
        if(f.keyPrefix!=null)query.setParameter("prefix",f.keyPrefix);
        if(f.createdFrom!=null)query.setParameter("from",new Date(f.createdFrom));
        if(f.createdTo!=null)query.setParameter("to",new Date(f.createdTo));
    }
    /** Newest non-archived template draft for the event kind and channel, or null. */
    public NotificationTemplateDraft latestTemplate(String eventKind,String channel) {
        List<NotificationTemplateDraft> rows=entityManager.createQuery("select t from NotificationTemplateDraft t where t.eventKind=:kind and t.channel=:channel and t.archivedAt is null order by t.updatedAt desc, t.templateVersion desc",NotificationTemplateDraft.class)
            .setParameter("kind",eventKind).setParameter("channel",channel).setMaxResults(1).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
}
