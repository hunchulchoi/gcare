package kr.gcare.persistence.notification;

import java.util.*;
import javax.persistence.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Repository;

/** Standard JPA/JPQL only. Transaction boundaries belong to the callers. */
@Repository
public class NotificationDispatchRepository {
    private static final List<String> CHANNELS=Arrays.asList(NotificationDispatch.ALIMTALK,NotificationDispatch.SMS);
    @PersistenceContext private EntityManager entityManager;
    @Autowired private Environment environment;

    /** Creates the initial dispatches of a new event in the caller's transaction (outbox). Channels default to ALIMTALK only. */
    public void createForEvent(NotificationEvent event) {
        Date now=new Date();
        for(String channel:configuredChannels())entityManager.persist(new NotificationDispatch(event,event.getRecipientMemberId(),channel,null,now));
        entityManager.flush();
    }
    private List<String> configuredChannels() {
        String value=environment.getProperty("gcare.notification.dispatch.channels","ALIMTALK");List<String> channels=new ArrayList<>();
        for(String part:value.split(",")){String channel=part.trim();if(CHANNELS.contains(channel)&&!channels.contains(channel))channels.add(channel);}
        return channels.isEmpty()?Collections.singletonList(NotificationDispatch.ALIMTALK):channels;
    }
    public NotificationDispatch findByTarget(String eventId,String recipientMemberId,String channel) {
        List<NotificationDispatch> found=entityManager.createQuery("select d from NotificationDispatch d where d.event.eventId=:e and d.recipientMemberId=:r and d.channel=:c",NotificationDispatch.class)
            .setParameter("e",eventId).setParameter("r",recipientMemberId).setParameter("c",channel).getResultList();
        return found.isEmpty()?null:found.get(0);
    }
    /** Finds or creates the unique (event, recipient, channel) dispatch. A concurrent duplicate surfaces as a constraint violation on flush. */
    public NotificationDispatch ensure(String eventId,String recipientMemberId,String channel,NotificationDispatch fallbackOf,Date now) {
        NotificationDispatch existing=findByTarget(eventId,recipientMemberId,channel);if(existing!=null)return existing;
        NotificationDispatch created=new NotificationDispatch(entityManager.getReference(NotificationEvent.class,eventId),recipientMemberId,channel,fallbackOf,now);
        entityManager.persist(created);entityManager.flush();return created;
    }
    /** The primary (first by channel name) dispatch of an event, or null. Used to build the demo preview for an action response. */
    public NotificationDispatch firstOf(String eventId) {
        List<NotificationDispatch> rows=entityManager.createQuery("select d from NotificationDispatch d where d.event.eventId=:e order by d.channel, d.dispatchId",NotificationDispatch.class)
            .setParameter("e",eventId).setMaxResults(1).getResultList();
        return rows.isEmpty()?null:rows.get(0);
    }
    public NotificationDispatch find(String dispatchId){return entityManager.find(NotificationDispatch.class,dispatchId);}
    public List<String> dueIds(Date now,int limit) {
        return entityManager.createQuery("select d.dispatchId from NotificationDispatch d where d.status in ('PENDING','FAILED') and d.nextAttemptAt<=:now order by d.nextAttemptAt, d.dispatchId",String.class)
            .setParameter("now",now).setMaxResults(limit).getResultList();
    }
    /** Atomic compare-and-set claim: exactly one concurrent worker gets 1. */
    public int claim(String dispatchId,Date now) {
        return entityManager.createQuery("update NotificationDispatch d set d.status='SENDING', d.claimedAt=:now, d.updatedAt=:now, d.version=d.version+1 "
            +"where d.dispatchId=:id and d.status in ('PENDING','FAILED') and d.nextAttemptAt<=:now").setParameter("now",now).setParameter("id",dispatchId).executeUpdate();
    }
    /** Releases claims of workers that died; the attempt is not counted. */
    public int releaseStale(Date cutoff,Date now) {
        return entityManager.createQuery("update NotificationDispatch d set d.status='FAILED', d.nextAttemptAt=:now, d.claimedAt=null, d.updatedAt=:now, d.lastResultCode='CLAIM_EXPIRED', d.version=d.version+1 "
            +"where d.status='SENDING' and d.claimedAt<:cutoff").setParameter("now",now).setParameter("cutoff",cutoff).executeUpdate();
    }
    public int attemptRows(String dispatchId) {
        return entityManager.createQuery("select count(a) from NotificationDispatchAttempt a where a.dispatch.dispatchId=:id",Long.class).setParameter("id",dispatchId).getSingleResult().intValue();
    }
    public String lastAttemptId(String dispatchId) {
        List<String> ids=entityManager.createQuery("select a.attemptId from NotificationDispatchAttempt a where a.dispatch.dispatchId=:id order by a.attemptNo desc",String.class)
            .setParameter("id",dispatchId).setMaxResults(1).getResultList();
        return ids.isEmpty()?null:ids.get(0);
    }
    public void insertAttempt(NotificationDispatchAttempt attempt){entityManager.persist(attempt);entityManager.flush();}
}
