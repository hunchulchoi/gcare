package kr.gcare.service;

import java.time.LocalDate;
import java.util.*;
import kr.gcare.persistence.review.ReviewDecisionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single source of the "currently approved caregiver" rule. Development assumption v0: every current (latest per item) decision
 * of the caregiver's most recently reviewed profile submission is APPROVE and valid today. Used by match eligibility and the public profile.
 */
@Service @Transactional(readOnly=true)
public class CaregiverApprovalService {
    private final ReviewDecisionRepository decisions;
    public CaregiverApprovalService(ReviewDecisionRepository decisions){this.decisions=decisions;}
    /** Returns the approved submission id, or null when the caregiver is not currently approved. */
    public String currentApprovedSubmissionId(String caregiver) {
        List<Object[]> rows=decisions.currentDecisions(caregiver);String today=LocalDate.now().toString();
        if(rows.isEmpty())return null;
        for(Object[] row:rows)if(!"APPROVE".equals(row[1])||row[2]!=null&&today.compareTo((String)row[2])<0
                ||row[3]!=null&&today.compareTo((String)row[3])>0)return null;
        return (String)rows.get(0)[0];
    }
    /** Approved submission and the earliest end date (yyyy-MM-dd) among its decisions, or null when no decision has an end date. */
    public static final class Approval {
        private final String submissionId,validUntil;
        Approval(String submissionId,String validUntil){this.submissionId=submissionId;this.validUntil=validUntil;}
        public String getSubmissionId(){return submissionId;}
        public String getValidUntil(){return validUntil;}
    }
    /** Batch version of currentApprovedSubmissionId for every reviewed caregiver using one query (no per-caregiver lookups). */
    public Map<String,Approval> currentApprovals() {
        String today=LocalDate.now().toString();Map<String,Boolean> ok=new HashMap<>();Map<String,String> submission=new HashMap<>(),until=new HashMap<>();
        for(Object[] row:decisions.allCurrentDecisions()) {
            String member=(String)row[0];
            boolean valid="APPROVE".equals(row[2])&&(row[3]==null||today.compareTo((String)row[3])>=0)&&(row[4]==null||today.compareTo((String)row[4])<=0);
            ok.merge(member,valid,(a,b)->a&&b);submission.put(member,(String)row[1]);
            if(row[4]!=null)until.merge(member,(String)row[4],(a,b)->a.compareTo(b)<=0?a:b);
        }
        Map<String,Approval> result=new HashMap<>();
        for(Map.Entry<String,Boolean> entry:ok.entrySet())if(entry.getValue())result.put(entry.getKey(),new Approval(submission.get(entry.getKey()),until.get(entry.getKey())));
        return result;
    }
    public boolean isCurrentlyApproved(String caregiver){return currentApprovedSubmissionId(caregiver)!=null;}
}
