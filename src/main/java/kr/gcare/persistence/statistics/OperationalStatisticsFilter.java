package kr.gcare.persistence.statistics;

import java.time.Instant;
import java.time.LocalDate;

/**
 * The single filter shared by the statistics screen API and the CSV export (ICARE-44/45). The period is on the request creation time:
 * {@code from} is inclusive and {@code to} exclusive (the start of the day after the last selected Asia/Seoul day); either may be null.
 */
public final class OperationalStatisticsFilter {
    public final LocalDate fromDate,toDate;
    public final Instant from,to;
    public final String regionCode,careType;
    public OperationalStatisticsFilter(LocalDate fromDate,LocalDate toDate,Instant from,Instant to,String regionCode,String careType) {
        this.fromDate=fromDate;this.toDate=toDate;this.from=from;this.to=to;this.regionCode=regionCode;this.careType=careType;
    }
}
