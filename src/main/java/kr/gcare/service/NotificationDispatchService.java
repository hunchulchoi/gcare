package kr.gcare.service;

import java.util.*;
import java.util.concurrent.Callable;
import kr.gcare.persistence.notification.*;
import kr.gcare.security.AccessPolicy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends due dispatches outside any business transaction. Each step (claim, attempt record) is its own short transaction;
 * the vendor call runs between them with no transaction open. All retry values are development assumptions pending agreement.
 */
@Service
public class NotificationDispatchService {
    public static final class Summary { public int claimed,sent,retrying,givenUp,notSent,demo,deferred; }
    private static final class Claimed { String dispatchId,channel,recipient,eventKind;int attemptCount; }
    private static final class Outcome { String result,code,message,vendorRef;boolean counted,permanent; }

    private final TransactionTemplate tx;private final NotificationDispatchRepository repository;private final Environment environment;
    private final AccessPolicy access;private final NotificationSender sender;private final NotificationContactResolver resolver;private final NoticeQuietHours quietHours;

    @Autowired public NotificationDispatchService(PlatformTransactionManager tm,NotificationDispatchRepository repository,Environment environment,AccessPolicy access,
            ObjectProvider<NotificationSender> sender,ObjectProvider<NotificationContactResolver> resolver,ObjectProvider<NoticeQuietHours> quietHours) {
        this(tm,repository,environment,access,sender.getIfAvailable(),resolver.getIfAvailable(),quietHours.getIfAvailable());
    }
    public NotificationDispatchService(PlatformTransactionManager tm,NotificationDispatchRepository repository,Environment environment,AccessPolicy access,
            NotificationSender sender,NotificationContactResolver resolver) {
        this(tm,repository,environment,access,sender,resolver,null);
    }
    public NotificationDispatchService(PlatformTransactionManager tm,NotificationDispatchRepository repository,Environment environment,AccessPolicy access,
            NotificationSender sender,NotificationContactResolver resolver,NoticeQuietHours quietHours) {
        this.quietHours=quietHours!=null?quietHours:new ConfiguredNoticeQuietHours(environment);
        this.tx=new TransactionTemplate(tm);this.repository=repository;this.environment=environment;this.access=access;
        this.sender=sender!=null?sender:new NotificationSender() {
            public boolean isEnabled(){return false;}
            public SendResult send(SendRequest request){throw new IllegalStateException("SENDER_DISABLED");}
        };
        this.resolver=resolver!=null?resolver:new NotificationContactResolver() {
            public boolean isConfigured(){return false;}
            public Optional<String> resolve(String memberId,String channel){return Optional.empty();}
        };
    }

    public Summary processDue(Authentication auth,int limit) {
        if(!access.hasRole(auth,"ADMIN"))throw new ReviewDecisionFailure(403,"ACCESS_DENIED");
        if(limit<1||limit>100)throw new ReviewDecisionFailure(400,"INVALID_PROCESS_LIMIT");
        return processDue(new Date(),limit);
    }

    public Summary processDue(final Date now,int limit) {
        final Date cutoff=new Date(now.getTime()-minutes("claim-timeout-minutes",10)*60_000L);
        in(() -> repository.releaseStale(cutoff,now));
        List<String> ids=in(() -> repository.dueIds(now,Math.max(1,Math.min(limit,100))));
        Summary summary=new Summary();
        for(final String id:ids) {
            Claimed claimed=in(() -> claim(id,now));if(claimed==null)continue;
            summary.claimed++;if(defer(claimed,now,summary))continue;settle(claimed,deliver(claimed),now,summary);
        }
        return summary;
    }

    /** Reminder notices (next-day and manual) are not sent in quiet hours: the claim is returned to PENDING until the next allowed time, with no attempt recorded or counted. */
    private boolean defer(final Claimed c,final Date now,Summary summary) {
        if(!"ACTIVITY_REPORT_REMINDER".equals(c.eventKind)&&!"SATISFACTION_REVIEW_REMINDER".equals(c.eventKind))return false;
        if(quietHours.allowedAt(now.toInstant()))return false;
        final Date next=Date.from(quietHours.nextAllowed(now.toInstant()));
        in(() -> {repository.find(c.dispatchId).settle(NotificationDispatch.PENDING,c.attemptCount,next,"QUIET_HOURS",null,now);return null;});
        summary.deferred++;return true;
    }

    /** Finds or creates the dispatch for (event, recipient, channel). Safe to call concurrently and repeatedly. */
    public String ensureDispatch(final String eventId,final String recipientMemberId,final String channel) {
        if(!NotificationDispatch.ALIMTALK.equals(channel)&&!NotificationDispatch.SMS.equals(channel))throw new IllegalArgumentException("channel");
        try {
            return in(() -> repository.ensure(eventId,recipientMemberId,channel,null,new Date()).getDispatchId());
        } catch(DataAccessException | javax.persistence.PersistenceException duplicate) {
            NotificationDispatch existing=in(() -> repository.findByTarget(eventId,recipientMemberId,channel));
            if(existing==null)throw duplicate;return existing.getDispatchId();
        }
    }

    private Claimed claim(String id,Date now) {
        if(repository.claim(id,now)!=1)return null;
        NotificationDispatch d=repository.find(id);Claimed c=new Claimed();
        c.dispatchId=id;c.channel=d.getChannel();c.recipient=d.getRecipientMemberId();c.eventKind=d.getEvent().getEventKind();c.attemptCount=d.getAttemptCount();return c;
    }

    /** Runs with no transaction open. The contact lives only in local variables. */
    private Outcome deliver(Claimed c) {
        Outcome o=new Outcome();
        try {
            if(!sender.isEnabled())return notSent(o,"SENDER_DISABLED");
            String contact=null;
            if(!sender.isDemo()) {
                if(!resolver.isConfigured())return notSent(o,"CONTACT_SOURCE_UNCONFIGURED");
                Optional<String> resolved=resolver.resolve(c.recipient,c.channel);
                if(!resolved.isPresent()){o.result=NotificationDispatchAttempt.FAILED;o.code="CONTACT_UNAVAILABLE";o.counted=o.permanent=true;return o;}
                contact=resolved.get();
            }
            NotificationSender.SendResult r=sender.send(new NotificationSender.SendRequest(c.dispatchId,c.attemptCount+1,c.channel,c.eventKind,contact));
            o.counted=true;o.code=safeCode(r.code);o.message=safeMessage(r.message);o.vendorRef=r.vendorRef==null?null:safeCode(r.vendorRef);
            o.result=r.outcome==NotificationSender.SendResult.Outcome.SENT?NotificationDispatchAttempt.SENT
                :r.outcome==NotificationSender.SendResult.Outcome.DEMO?NotificationDispatchAttempt.DEMO:NotificationDispatchAttempt.FAILED;
            o.permanent=r.outcome==NotificationSender.SendResult.Outcome.PERMANENT_FAILURE;
        } catch(RuntimeException e) {
            // Only the class name is kept: exception messages can contain the contact.
            o.result=NotificationDispatchAttempt.FAILED;o.code="SEND_EXCEPTION";o.message=e.getClass().getSimpleName();o.counted=true;o.permanent=false;o.vendorRef=null;
        }
        return o;
    }
    private static Outcome notSent(Outcome o,String code){o.result=NotificationDispatchAttempt.NOT_SENT;o.code=code;return o;}

    private void settle(final Claimed c,final Outcome o,final Date now,final Summary summary) {
        in(() -> {
            NotificationDispatch d=repository.find(c.dispatchId);
            int attemptNo=repository.attemptRows(c.dispatchId)+1;
            repository.insertAttempt(new NotificationDispatchAttempt(d,attemptNo,repository.lastAttemptId(c.dispatchId),o.result,o.code,o.message,o.vendorRef,now,now));
            int count=d.getAttemptCount()+(o.counted?1:0);
            if(NotificationDispatchAttempt.SENT.equals(o.result)){d.settle(NotificationDispatch.SENT,count,null,o.code,null,now);summary.sent++;}
            else if(NotificationDispatchAttempt.DEMO.equals(o.result)){d.settle(NotificationDispatch.DEMO_SENT,count,null,o.code,null,now);summary.demo++;}
            else if(!o.counted){d.settle(NotificationDispatch.PENDING,count,plus(now,minutes("disabled-recheck-minutes",15)),o.code,null,now);summary.notSent++;}
            else if(!o.permanent&&count<maxAttempts()){d.settle(NotificationDispatch.FAILED,count,plus(now,backoff(count)),o.code,o.message,now);summary.retrying++;}
            else {
                d.settle(NotificationDispatch.GIVEN_UP,count,null,o.code,o.message,now);summary.givenUp++;
                if(NotificationDispatch.ALIMTALK.equals(d.getChannel())&&environment.getProperty("gcare.notification.dispatch.sms-fallback-enabled",Boolean.class,false))
                    repository.ensure(d.getEvent().getEventId(),d.getRecipientMemberId(),NotificationDispatch.SMS,d,now);
            }
            return null;
        });
    }

    private int maxAttempts(){Integer v=environment.getProperty("gcare.notification.dispatch.max-attempts",Integer.class,3);return v<1||v>10?3:v;}
    private int minutes(String key,int fallback){Integer v=environment.getProperty("gcare.notification.dispatch."+key,Integer.class,fallback);return v<0||v>1440?fallback:v;}
    /** Minutes to wait after the n-th counted failure; the last value repeats. Default 5,15. */
    private int backoff(int failures) {
        String[] parts=environment.getProperty("gcare.notification.dispatch.backoff-minutes","5,15").split(",");int[] values=new int[parts.length];
        try{for(int i=0;i<parts.length;i++){values[i]=Integer.parseInt(parts[i].trim());if(values[i]<0||values[i]>1440)throw new NumberFormatException();}}
        catch(NumberFormatException e){values=new int[]{5,15};}
        return values[Math.min(failures,values.length)-1];
    }
    private static Date plus(Date d,int minutes){return new Date(d.getTime()+minutes*60_000L);}
    static String safeCode(String code){String v=code==null||code.isEmpty()?"UNKNOWN":code.replaceAll("[^A-Za-z0-9_.-]","_");return v.length()>64?v.substring(0,64):v;}
    /** Vendor text is stored only after masking long digit runs and e-mail-like tokens. */
    static String safeMessage(String message) {
        if(message==null)return null;
        String v=message.replaceAll("(?<=\\d)[- ](?=\\d)","").replaceAll("\\d{6,}","***").replaceAll("\\S+@\\S+","***");
        return v.length()>200?v.substring(0,200):v;
    }
    private <T> T in(final Callable<T> work) {
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx.execute(status -> { try{return work.call();}catch(RuntimeException e){throw e;}catch(Exception e){throw new IllegalStateException(e);} });
    }
}
