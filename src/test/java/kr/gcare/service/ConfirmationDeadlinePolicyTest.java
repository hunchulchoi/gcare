package kr.gcare.service;

import static org.junit.Assert.*;

import java.time.*;
import org.junit.Test;
import org.springframework.mock.env.MockEnvironment;

/** ICARE-26 deadline: end of the 3rd business day counted from the day after approval (Asia/Seoul). */
public class ConfirmationDeadlinePolicyTest {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static ConfirmationDeadlinePolicy policy(String holidays) {
        MockEnvironment environment = new MockEnvironment();
        if (holidays != null) environment.setProperty("gcare.calendar.holidays", holidays);
        return new BusinessDayConfirmationDeadlinePolicy(new ConfiguredBusinessCalendar(environment));
    }
    private static Instant at(String dateTime) { return LocalDateTime.parse(dateTime).atZone(SEOUL).toInstant(); }
    private static String deadline(ConfirmationDeadlinePolicy policy, String approvedAt) {
        return policy.deadline(at(approvedAt)).atZone(SEOUL).toLocalDateTime().toString();
    }

    @Test public void threeBusinessDaysStartAtTheDayAfterApprovalAndEndAtTheLastMillisecond() {
        // 2026-10-15 is a Thursday: Fri 16, Mon 19, Tue 20.
        assertEquals("2026-10-20T23:59:59.999", deadline(policy(null), "2026-10-15T09:30:00"));
        assertEquals("2026-10-20T23:59:59.999", deadline(policy(null), "2026-10-15T23:59:59"));
        // Friday approval: Mon, Tue, Wed. Weekend approval counts from Monday.
        assertEquals("2026-10-21T23:59:59.999", deadline(policy(null), "2026-10-16T10:00:00"));
        assertEquals("2026-10-21T23:59:59.999", deadline(policy(null), "2026-10-17T10:00:00"));
        assertEquals("2026-10-21T23:59:59.999", deadline(policy(null), "2026-10-18T10:00:00"));
    }

    @Test public void configuredHolidaysAreSkippedAndInvalidEntriesIgnored() {
        assertEquals("2026-10-22T23:59:59.999", deadline(policy("2026-10-19, not-a-date ,"), "2026-10-16T10:00:00"));
        assertEquals("2026-10-21T23:59:59.999", deadline(policy("nonsense"), "2026-10-16T10:00:00"));
        ConfiguredBusinessCalendar calendar = new ConfiguredBusinessCalendar(new MockEnvironment().withProperty("gcare.calendar.holidays", "2026-10-09"));
        assertFalse(calendar.isBusinessDay(LocalDate.parse("2026-10-09")));
        assertTrue(calendar.isBusinessDay(LocalDate.parse("2026-10-08")));
        assertFalse(calendar.isBusinessDay(LocalDate.parse("2026-10-10")));
    }

    @Test public void approvalDateIsTheSeoulCalendarDayNotTheUtcDay() {
        // 2026-10-15T20:00Z is already Friday 05:00 in Seoul.
        assertEquals("2026-10-21T23:59:59.999", policy(null).deadline(Instant.parse("2026-10-15T20:00:00Z")).atZone(SEOUL).toLocalDateTime().toString());
    }

    @Test public void deadlineIsCappedAtTheCareStartAndNeverBeforeApproval() {
        ConfirmationDeadlinePolicy policy = policy(null);
        Instant approved = at("2026-10-15T09:30:00");
        // Care starts before the 3rd business day (2026-10-20 end of day): the care start is the deadline.
        assertEquals(at("2026-10-17T10:00:00"), policy.deadline(approved, at("2026-10-17T10:00:00")));
        // Care starts after the business-day deadline: unchanged.
        assertEquals(policy.deadline(approved), policy.deadline(approved, at("2026-10-30T10:00:00")));
        // Care already started at approval: the approval time, so the auto-cancel run takes it next.
        assertEquals(approved, policy.deadline(approved, at("2026-10-15T08:00:00")));
    }
}
