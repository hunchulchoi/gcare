package kr.gcare.service;

import java.time.Instant;
import java.time.LocalDate;

/** When the next-day notice run happens and which calendar day a run at a given moment is for. Policy point; no scheduler exists in this build. */
public interface NextDayNoticeSchedule {
    /** The notice date processed by a run at {@code now}. */
    LocalDate runDate(Instant now);
    /** The first run time strictly after {@code now}. */
    Instant nextRunAt(Instant now);
}
