package kr.gcare.service;

import java.time.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * No sending during {@code gcare.notice.quiet-hours} (default 21:00-08:00, Asia/Seoul, may cross midnight). Equal start and end means no quiet hours;
 * an unparsable value falls back to the default. Development assumption pending agreement (docs/policy-consultation.md section 1).
 */
@Component
public class ConfiguredNoticeQuietHours implements NoticeQuietHours {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final Environment environment;
    public ConfiguredNoticeQuietHours(Environment environment){this.environment=environment;}

    public boolean allowedAt(Instant instant){return !quiet(window(),instant.atZone(SEOUL).toLocalTime());}
    public Instant nextAllowed(Instant instant) {
        LocalTime[] w=window();ZonedDateTime at=instant.atZone(SEOUL);
        if(!quiet(w,at.toLocalTime()))return instant;
        ZonedDateTime end=at.toLocalDate().atTime(w[1]).atZone(SEOUL);
        return (end.toInstant().isAfter(instant)?end:end.plusDays(1)).toInstant();
    }
    private static boolean quiet(LocalTime[] w,LocalTime t) {
        if(w[0].equals(w[1]))return false;
        return w[0].isBefore(w[1])?!t.isBefore(w[0])&&t.isBefore(w[1]):!t.isBefore(w[0])||t.isBefore(w[1]);
    }
    private LocalTime[] window() {
        try {
            String[] parts=environment.getProperty("gcare.notice.quiet-hours","21:00-08:00").split("-");
            if(parts.length!=2)throw new IllegalArgumentException();
            return new LocalTime[]{LocalTime.parse(parts[0].trim()),LocalTime.parse(parts[1].trim())};
        } catch(RuntimeException invalid){return new LocalTime[]{LocalTime.of(21,0),LocalTime.of(8,0)};}
    }
}
