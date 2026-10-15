package kr.gcare.service;

import java.time.LocalDate;
import java.util.List;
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
    public boolean isCurrentlyApproved(String caregiver){return currentApprovedSubmissionId(caregiver)!=null;}
}
