package kr.gcare.service;

import java.util.Date;
import org.springframework.stereotype.Component;

/** Interim policy (docs/policy-consultation.md section 7): the owner may edit within 7 days of creation. */
@Component
public class DefaultReportEditPolicy implements ReportEditPolicy {
    public static final long WINDOW_MILLIS=7L*24*60*60*1000;
    @Override public Date editableUntil(Date createdAt){return new Date(createdAt.getTime()+WINDOW_MILLIS);}
}
