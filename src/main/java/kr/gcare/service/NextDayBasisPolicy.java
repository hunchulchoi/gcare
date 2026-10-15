package kr.gcare.service;

import java.time.LocalDate;

/** Which notice date a finished care belongs to (the "next day" basis). Policy point for multi-day care. */
public interface NextDayBasisPolicy {
    /** The notice date for care that ended at {@code careEndAtMillis}. */
    LocalDate noticeDate(long careEndAtMillis);
    /** The care end window [from, to) in epoch millis whose {@link #noticeDate} is {@code noticeDate}. */
    long[] careEndWindow(LocalDate noticeDate);
}
