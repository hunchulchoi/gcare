package kr.gcare.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

/** Interim policy (docs/policy-consultation.md section 8): average rounded half up to one decimal, shown only from 3 reviews. */
@Component
public class DefaultSatisfactionAggregatePolicy implements SatisfactionAggregatePolicy {
    public static final int MINIMUM_COUNT=3;
    @Override public SatisfactionSummary summarize(long count,long scoreSum) {
        if(count<MINIMUM_COUNT)return new SatisfactionSummary(null,count);
        return new SatisfactionSummary(BigDecimal.valueOf(scoreSum).divide(BigDecimal.valueOf(count),1,RoundingMode.HALF_UP),count);
    }
}
