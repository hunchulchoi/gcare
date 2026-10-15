package kr.gcare.service;

import java.time.*;
import org.springframework.stereotype.Component;

/** End (23:59:59.999, Asia/Seoul) of the 3rd business day, counting from the day after approval. */
@Component
public class BusinessDayConfirmationDeadlinePolicy implements ConfirmationDeadlinePolicy {
    static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    static final int BUSINESS_DAYS=3;
    private final BusinessCalendar calendar;
    public BusinessDayConfirmationDeadlinePolicy(BusinessCalendar calendar){this.calendar=calendar;}

    public Instant deadline(Instant approvedAt) {
        LocalDate day=approvedAt.atZone(SEOUL).toLocalDate();
        for(int counted=0;counted<BUSINESS_DAYS;) {
            day=day.plusDays(1);
            if(calendar.isBusinessDay(day))counted++;
        }
        return day.plusDays(1).atStartOfDay(SEOUL).toInstant().minusMillis(1);
    }
}
