package kr.gcare.service;

import org.junit.Test;
import static org.junit.Assert.*;

public class DefaultSatisfactionAggregatePolicyTest {
    private final SatisfactionAggregatePolicy policy=new DefaultSatisfactionAggregatePolicy();
    @Test public void averageIsRoundedHalfUpToOneDecimalFromThreeReviews() {
        SatisfactionSummary summary=policy.summarize(4,17);
        assertEquals("4.3",summary.getAverage().toPlainString());assertEquals(4,summary.getCount());assertFalse(summary.isInsufficient());
        assertEquals("4.0",policy.summarize(3,12).getAverage().toPlainString());
        assertEquals("3.7",policy.summarize(3,11).getAverage().toPlainString());
        assertEquals("4.7",policy.summarize(3,14).getAverage().toPlainString());
    }
    @Test public void fewerThanThreeReviewsHideTheAverageButKeepTheCount() {
        for(int count=0;count<3;count++) {
            SatisfactionSummary summary=policy.summarize(count,5L*count);
            assertNull(summary.getAverage());assertEquals(count,summary.getCount());assertTrue(summary.isInsufficient());
        }
    }
}
