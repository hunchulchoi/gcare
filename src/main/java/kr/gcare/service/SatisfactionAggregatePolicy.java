package kr.gcare.service;

/**
 * How the satisfaction scores of one caregiver are shown (ICARE-35). The reviews that count (completed, USED, with a score) are selected by
 * the repository; this policy decides rounding and the minimum review count. Interim policy; replace the implementation when the agency decides.
 */
public interface SatisfactionAggregatePolicy {
    /** @param count number of counted reviews @param scoreSum sum of their scores */
    SatisfactionSummary summarize(long count,long scoreSum);
}
