package kr.gcare.service;

import java.time.*;
import org.junit.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.Assert.*;

public class NoticePolicyDefaultsTest {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private static Instant at(String dateTime){return LocalDateTime.parse(dateTime).atZone(SEOUL).toInstant();}

    @Test public void scheduleDefaultsToTenOclockSeoulAndNextRunIsStrictlyAfterNow() {
        NextDayNoticeSchedule s=new ConfiguredNextDayNoticeSchedule(new MockEnvironment());
        assertEquals(LocalDate.of(2026,10,15),s.runDate(at("2026-10-15T00:30:00")));
        assertEquals(LocalDate.of(2026,10,15),s.runDate(at("2026-10-15T23:59:00")));
        assertEquals(at("2026-10-15T10:00:00"),s.nextRunAt(at("2026-10-15T09:59:59")));
        assertEquals(at("2026-10-16T10:00:00"),s.nextRunAt(at("2026-10-15T10:00:00")));
        assertEquals(at("2026-10-16T10:00:00"),s.nextRunAt(at("2026-10-15T23:00:00")));
    }
    @Test public void scheduleReadsConfiguredRunTimeAndFallsBackWhenInvalid() {
        assertEquals(at("2026-10-15T09:30:00"),new ConfiguredNextDayNoticeSchedule(new MockEnvironment().withProperty("gcare.notice.next-day.run-time","09:30")).nextRunAt(at("2026-10-15T00:00:00")));
        assertEquals(at("2026-10-15T10:00:00"),new ConfiguredNextDayNoticeSchedule(new MockEnvironment().withProperty("gcare.notice.next-day.run-time","bad")).nextRunAt(at("2026-10-15T00:00:00")));
    }
    @Test public void basisPolicyUsesDayAfterCareEndInSeoul() {
        NextDayBasisPolicy p=new DayAfterCareEndBasisPolicy();
        assertEquals(LocalDate.of(2026,10,16),p.noticeDate(at("2026-10-15T23:59:00").toEpochMilli()));
        assertEquals(LocalDate.of(2026,10,16),p.noticeDate(at("2026-10-15T00:00:00").toEpochMilli()));
        long[] w=p.careEndWindow(LocalDate.of(2026,10,16));
        assertEquals(at("2026-10-15T00:00:00").toEpochMilli(),w[0]);assertEquals(at("2026-10-16T00:00:00").toEpochMilli(),w[1]);
    }
    @Test public void quietHoursDefaultToTwentyOneToEightAcrossMidnight() {
        NoticeQuietHours q=new ConfiguredNoticeQuietHours(new MockEnvironment());
        assertTrue(q.allowedAt(at("2026-10-15T08:00:00")));assertTrue(q.allowedAt(at("2026-10-15T20:59:59")));
        assertFalse(q.allowedAt(at("2026-10-15T21:00:00")));assertFalse(q.allowedAt(at("2026-10-16T07:59:59")));assertFalse(q.allowedAt(at("2026-10-15T00:00:00")));
        assertEquals(at("2026-10-15T12:00:00"),q.nextAllowed(at("2026-10-15T12:00:00")));
        assertEquals(at("2026-10-16T08:00:00"),q.nextAllowed(at("2026-10-15T21:00:00")));
        assertEquals(at("2026-10-15T08:00:00"),q.nextAllowed(at("2026-10-15T03:00:00")));
    }
    @Test public void quietHoursReadConfigAndInvalidFallsBackToDefaultAndEmptyWindowDisables() {
        NoticeQuietHours custom=new ConfiguredNoticeQuietHours(new MockEnvironment().withProperty("gcare.notice.quiet-hours","22:00-07:00"));
        assertTrue(custom.allowedAt(at("2026-10-15T21:30:00")));assertFalse(custom.allowedAt(at("2026-10-15T22:00:00")));
        NoticeQuietHours bad=new ConfiguredNoticeQuietHours(new MockEnvironment().withProperty("gcare.notice.quiet-hours","nonsense"));
        assertFalse(bad.allowedAt(at("2026-10-15T22:00:00")));assertTrue(bad.allowedAt(at("2026-10-15T20:00:00")));
        NoticeQuietHours none=new ConfiguredNoticeQuietHours(new MockEnvironment().withProperty("gcare.notice.quiet-hours","08:00-08:00"));
        assertTrue(none.allowedAt(at("2026-10-15T23:00:00")));
    }
}
