package kr.gcare.service;

import java.time.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Daily at {@code gcare.notice.next-day.run-time} (default 10:00) in Asia/Seoul. Development assumption pending agreement (docs/policy-consultation.md section 1). */
@Component
public class ConfiguredNextDayNoticeSchedule implements NextDayNoticeSchedule {
    static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final Environment environment;
    public ConfiguredNextDayNoticeSchedule(Environment environment){this.environment=environment;}

    public LocalDate runDate(Instant now){return now.atZone(SEOUL).toLocalDate();}
    public Instant nextRunAt(Instant now) {
        ZonedDateTime today=now.atZone(SEOUL).toLocalDate().atTime(runTime()).atZone(SEOUL);
        return (today.toInstant().isAfter(now)?today:today.plusDays(1)).toInstant();
    }
    private LocalTime runTime() {
        try{return LocalTime.parse(environment.getProperty("gcare.notice.next-day.run-time","10:00").trim());}
        catch(RuntimeException invalid){return LocalTime.of(10,0);}
    }
}
