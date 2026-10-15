package kr.gcare.service;

import java.time.*;
import org.springframework.stereotype.Component;

/** Notice date = calendar day after the care end date (Asia/Seoul). Development assumption pending agreement (docs/policy-consultation.md section 1). */
@Component
public class DayAfterCareEndBasisPolicy implements NextDayBasisPolicy {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    public LocalDate noticeDate(long careEndAtMillis){return Instant.ofEpochMilli(careEndAtMillis).atZone(SEOUL).toLocalDate().plusDays(1);}
    public long[] careEndWindow(LocalDate noticeDate) {
        return new long[]{noticeDate.minusDays(1).atStartOfDay(SEOUL).toInstant().toEpochMilli(),noticeDate.atStartOfDay(SEOUL).toInstant().toEpochMilli()};
    }
}
