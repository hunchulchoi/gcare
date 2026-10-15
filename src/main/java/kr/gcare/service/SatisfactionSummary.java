package kr.gcare.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/** Public satisfaction summary of one caregiver: the average (null when too few reviews), the review count and no review text. */
public final class SatisfactionSummary {
    private final BigDecimal average;
    private final long count;
    public SatisfactionSummary(BigDecimal average,long count){this.average=average;this.count=count;}
    public BigDecimal getAverage(){return average;}
    public long getCount(){return count;}
    public boolean isInsufficient(){return average==null;}
    public Map<String,Object> toView() {
        Map<String,Object> view=new LinkedHashMap<>();view.put("average",average);view.put("count",count);view.put("insufficient",isInsufficient());return view;
    }
}
