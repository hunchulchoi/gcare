package kr.gcare.service;

import java.util.Collections;
import kr.gcare.persistence.profile.CaregiverProfileRevision;
import kr.gcare.persistence.review.ReviewDecision;
import kr.gcare.persistence.review.ReviewDecisionRepository;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import org.springframework.stereotype.Component;

/** Work-note parties for caregiver profile submissions and their review decisions: the submitting caregiver and administrators. */
public final class ProfileSubmissionNoteSubjects {
    private ProfileSubmissionNoteSubjects() { }
    public static String caseKey(String submissionId){return "PROFILE_SUBMISSION:"+submissionId;}

    @Component public static class Submissions implements WorkNoteSubjectResolver {
        private final ReviewDecisionRepository repository;
        public Submissions(ReviewDecisionRepository repository){this.repository=repository;}
        @Override public WorkNoteSubjectType type(){return WorkNoteSubjectType.PROFILE_SUBMISSION;}
        @Override public Subject find(String id) {
            CaregiverProfileRevision s=repository.submission(id,false);
            return s==null?null:new Subject(caseKey(id),true,Collections.singleton(s.getMemberId()),"CAREGIVER",true);
        }
    }

    @Component public static class Decisions implements WorkNoteSubjectResolver {
        private final ReviewDecisionRepository repository;
        public Decisions(ReviewDecisionRepository repository){this.repository=repository;}
        @Override public WorkNoteSubjectType type(){return WorkNoteSubjectType.REVIEW_DECISION;}
        @Override public Subject find(String id) {
            ReviewDecision d=repository.find(id);if(d==null)return null;CaregiverProfileRevision s=d.getSubmission();
            return new Subject(caseKey(s.getSubmissionId()),false,Collections.singleton(s.getMemberId()),"CAREGIVER",true);
        }
    }
}
