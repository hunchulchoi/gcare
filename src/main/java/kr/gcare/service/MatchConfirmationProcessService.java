package kr.gcare.service;

import java.time.*;
import java.util.*;
import kr.gcare.persistence.match.*;
import kr.gcare.persistence.notification.NotificationEvent;
import kr.gcare.persistence.notification.NotificationEventRepository;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confirmation deadline process (ICARE-26). No scheduler exists in this build: an administrator calls {@link #process} (or an operator job calls
 * {@link #runScheduled}). One run
 * <ol>
 * <li>cancels every APPROVED request whose confirmation deadline has passed (status CANCELLED, cause AUTO_CANCEL, MatchEvent by SYSTEM, a notice to both
 * sides, slot released), and then</li>
 * <li>reminds the sides that have not confirmed yet of every APPROVED request that was approved on the previous calendar day (Asia/Seoul).</li>
 * </ol>
 * Each request is re-read under its row lock before it changes, so a confirmation racing the cancellation ends in exactly one outcome, and the notification
 * business keys ({@code MATCH_AUTO_CANCELLED:<eventId>:<side>}, {@code MATCH_CONFIRM_REMINDER:<matchRequestId>:<side>}) make a repeated run a no-op.
 * The time comes from the injected {@link Clock}; the API accepts no client time. A confirmation that arrives after the deadline but before the run is accepted
 * (development assumption: the run, not the clock, ends the confirmation window).
 */
@Service
public class MatchConfirmationProcessService {
    static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    static final String REMINDER="MATCH_CONFIRM_REMINDER",AUTO_CANCELLED="MATCH_AUTO_CANCELLED";
    private final MatchConfirmationProcessRepository repository;private final NotificationEventRepository events;private final ActionNotifier notifier;
    private final AccessPolicy access;private final NextDayNoticeSchedule schedule;private final Clock clock;
    public MatchConfirmationProcessService(MatchConfirmationProcessRepository repository,NotificationEventRepository events,ActionNotifier notifier,AccessPolicy access,
            NextDayNoticeSchedule schedule,Clock clock) {
        this.repository=repository;this.events=events;this.notifier=notifier;this.access=access;this.schedule=schedule;this.clock=clock;
    }

    /** Administrator run at the current clock time. */
    @Transactional public Map<String,Object> process(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN")||!(auth.getPrincipal() instanceof MemberPrincipal))throw new MatchRequestFailure(403,"ACCESS_DENIED");
        Instant now=clock.instant();Map<String,Object> result=run(now);
        result.put("nextRunAt",OffsetDateTime.ofInstant(schedule.nextRunAt(now),SEOUL).toString());return result;
    }

    /** Entry point for a future scheduler (none exists in this build). Needs no caller authentication. */
    @Transactional public Map<String,Object> runScheduled(Instant now){return run(now);}

    private Map<String,Object> run(Instant now) {
        LocalDate today=schedule.runDate(now);Run run=new Run();
        Date nowDate=Date.from(now);
        for(String id:repository.expiredApprovals(nowDate))autoCancel(run,id,nowDate);
        Date from=Date.from(today.minusDays(1).atStartOfDay(SEOUL).toInstant()),to=Date.from(today.atStartOfDay(SEOUL).toInstant());
        for(String id:repository.approvedBetween(from,to))remind(run,id);
        Map<String,Object> result=run.result();result.put("date",today.toString());return result;
    }

    private void autoCancel(Run run,String id,Date now) {
        MatchRequest request=repository.lock(id);
        // Re-validated under the lock: a confirmation or another run may have decided the request since the list was read.
        Date deadline=request==null?null:request.getConfirmDeadlineAt();
        if(request==null||!"APPROVED".equals(request.getStatus())||deadline==null||!deadline.before(now)){run.skip("NOT_EXPIRED");return;}
        request.autoCancelRequested(now);
        MatchEvent event=repository.appendSystemCancellation(request);
        run.cancelled++;
        run.preview(notifier.match(AUTO_CANCELLED,":USER",request.getMemberId(),"USER",id,event.getEventId(),true),AUTO_CANCELLED+"USER");
        run.preview(notifier.match(AUTO_CANCELLED,":CAREGIVER",request.getCaregiverId(),"CAREGIVER",id,event.getEventId(),true),AUTO_CANCELLED+"CAREGIVER");
    }

    private void remind(Run run,String id) {
        MatchRequest request=repository.lock(id);
        if(request==null||!"APPROVED".equals(request.getStatus())){run.skip("NOT_APPROVED");return;}
        if(!request.isUserConfirmed())create(run,id,"USER",request.getMemberId());
        if(!request.isCaregiverConfirmed())create(run,id,"CAREGIVER",request.getCaregiverId());
    }
    private void create(Run run,String id,String side,String recipient) {
        String key=REMINDER+":"+id+":"+side;
        if(repository.eventExists(key)){run.skip("ALREADY_NOTIFIED");return;}
        NotificationEvent event=new NotificationEvent(REMINDER,key,recipient,id,null);
        events.insert(event);run.reminded++;
        run.preview(notifier.preview(event.getEventId(),REMINDER,side),REMINDER+side);
    }

    private static final class Run {
        int reminded,cancelled;final Map<String,Integer> skipped=new LinkedHashMap<>();
        final Set<String> previewed=new HashSet<>();final List<Map<String,Object>> previews=new ArrayList<>();
        void skip(String reason){skipped.merge(reason,1,Integer::sum);}
        /** Each kind and recipient side has one fixed content, so one preview of it represents the whole run. */
        void preview(Map<String,Object> preview,String key){if(preview!=null&&previewed.add(key))previews.add(preview);}
        Map<String,Object> result() {
            Map<String,Object> result=new LinkedHashMap<>();result.put("reminded",reminded);result.put("cancelled",cancelled);
            result.put("skippedByReason",skipped);result.put("notificationPreviews",previews);return result;
        }
    }
}
