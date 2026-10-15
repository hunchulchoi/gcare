package kr.gcare.service;

import java.time.LocalDate;

/** Which calendar days count as business days. Policy point (ICARE-26); the business-day basis is a development assumption pending agreement. */
public interface BusinessCalendar {
    boolean isBusinessDay(LocalDate date);
}
