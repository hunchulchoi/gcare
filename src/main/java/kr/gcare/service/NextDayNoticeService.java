package kr.gcare.service;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import kr.gcare.persistence.match.NextDayNoticeRepository;
import kr.gcare.persistence.notification.NotificationEvent;
import kr.gcare.persistence.notification.NotificationEventRepository;
import kr.gcare.security.AccessPolicy;
import kr.gcare.security.MemberPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Activity-report and review reminders for ended CONFIRMED matches. No scheduler exists in this build: an operator job (cron) is expected to call
 * {@link #process} once a day (operation policy, not decided). Each reminder is one NotificationEvent whose unique business key makes repeats a no-op:
 * {@code <KIND>:<matchRequestId>:NEXT_DAY} for the next-day run and {@code <KIND>:<matchRequestId>:MANUAL:<yyyyMMdd>} for an administrator reminder.
 */
@Service
public class NextDayNoticeService {
    static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    static final String ACTIVITY="ACTIVITY_REPORT_REMINDER",REVIEW="SATISFACTION_REVIEW_REMINDER";
    private final NextDayNoticeRepository repository;private final AccessPolicy access;private final NotificationEventRepository events;private final ActionNotifier notifier;
    private final NextDayNoticeSchedule schedule;private final NextDayBasisPolicy basis;
    public NextDayNoticeService(NextDayNoticeRepository repository,AccessPolicy access,NotificationEventRepository events,ActionNotifier notifier,NextDayNoticeSchedule schedule,NextDayBasisPolicy basis) {
        this.repository=repository;this.access=access;this.events=events;this.notifier=notifier;this.schedule=schedule;this.basis=basis;
    }

    /** Reminders for matches whose care ended on the calendar day before {@code date} (Asia/Seoul, default today). Multi-day care uses the care end date (development assumption). */
    @Transactional public Map<String,Object> process(Authentication auth,String date) {
        admin(auth);LocalDate today=LocalDate.now(SEOUL),day;
        try{day=date==null||date.isEmpty()?today:LocalDate.parse(date,DateTimeFormatter.ISO_LOCAL_DATE);}
        catch(RuntimeException ignored){throw failure(400,"INVALID_NEXT_DAY_DATE");}
        if(day.isAfter(today))throw failure(400,"INVALID_NEXT_DAY_DATE");
        Map<String,Object> result=processDay(day);result.put("nextRunAt",OffsetDateTime.ofInstant(schedule.nextRunAt(Instant.now()),SEOUL).toString());return result;
    }

    /** Entry point for a future scheduler (none exists in this build): runs the notice date the schedule assigns to {@code now}. Needs no caller authentication. */
    @Transactional public Map<String,Object> runScheduled(Instant now){return processDay(schedule.runDate(now));}

    private Map<String,Object> processDay(LocalDate day) {
        long[] window=basis.careEndWindow(day);Run run=new Run();
        for(String id:repository.endedBetween(window[0],window[1])) {
            Object[] match=repository.current(id);
            // Re-validated at creation time: the match may have been cancelled after the list was read.
            if(match==null||!"CONFIRMED".equals(match[0])){run.skip("NOT_CONFIRMED");continue;}
            remind(run,id,match,":NEXT_DAY");
        }
        Map<String,Object> result=run.result();result.put("date",day.toString());return result;
    }

    /** Manual reminder for the selected matches, at most once per match, kind and day (development assumption: the cooldown is one calendar day). */
    @Transactional public Map<String,Object> remind(Authentication auth,NextDayReminderInput input) {
        admin(auth);
        if(input==null||input.matchRequestIds==null||input.matchRequestIds.isEmpty()||input.matchRequestIds.size()>100)throw failure(400,"INVALID_NEXT_DAY_REMINDER");
        for(String id:input.matchRequestIds)if(id==null||id.isEmpty()||id.length()>36)throw failure(400,"INVALID_NEXT_DAY_REMINDER");
        String suffix=":MANUAL:"+DateTimeFormatter.BASIC_ISO_DATE.format(LocalDate.now(SEOUL));long now=System.currentTimeMillis();Run run=new Run();
        for(String id:new LinkedHashSet<>(input.matchRequestIds)) {
            Object[] match=repository.current(id);
            if(match==null||!"CONFIRMED".equals(match[0])){run.skip("NOT_FOUND_OR_NOT_CONFIRMED");continue;}
            if((Long)match[3]>now){run.skip("NOT_ENDED");continue;}
            remind(run,id,match,suffix);
        }
        return run.result();
    }

    private void remind(Run run,String id,Object[] match,String suffix) {
        if(repository.hasActivityReport(id))run.skip("ALREADY_REGISTERED");else create(run,ACTIVITY,id,(String)match[2],"CAREGIVER",suffix);
        if(repository.hasCompletedReview(id))run.skip("ALREADY_REGISTERED");else create(run,REVIEW,id,(String)match[1],"USER",suffix);
    }
    private void create(Run run,String kind,String matchRequestId,String recipient,String role,String suffix) {
        String key=kind+":"+matchRequestId+suffix;
        if(repository.eventExists(key)){run.skip("ALREADY_NOTIFIED");return;}
        NotificationEvent event=new NotificationEvent(kind,key,recipient,matchRequestId,null);
        events.insert(event);run.created(kind);
        // Each kind has one fixed content, so one preview per kind represents the whole run.
        if(run.previewed.add(kind)) {
            Map<String,Object> preview=notifier.preview(event.getEventId(),kind,role);
            if(preview!=null)run.previews.add(preview);
        }
    }
    private void admin(Authentication auth) {
        if(!access.hasRole(auth,"ADMIN")||!(auth.getPrincipal() instanceof MemberPrincipal))throw failure(403,"ACCESS_DENIED");
    }
    private NextDayNoticeFailure failure(int status,String code){return new NextDayNoticeFailure(status,code);}

    private static final class Run {
        int created,skipped;final Map<String,Integer> createdByKind=new LinkedHashMap<>(),skippedByReason=new LinkedHashMap<>();
        final Set<String> previewed=new HashSet<>();final List<Map<String,Object>> previews=new ArrayList<>();
        void created(String kind){created++;createdByKind.merge(kind,1,Integer::sum);}
        void skip(String reason){skipped++;skippedByReason.merge(reason,1,Integer::sum);}
        Map<String,Object> result() {
            Map<String,Object> result=new LinkedHashMap<>();result.put("created",created);result.put("skipped",skipped);
            result.put("createdByKind",createdByKind);result.put("skippedByReason",skippedByReason);result.put("notificationPreviews",previews);return result;
        }
    }
}
