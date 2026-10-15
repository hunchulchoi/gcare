package kr.gcare.service;

import java.util.HashMap;
import java.util.Map;
import kr.gcare.persistence.match.MatchRequestRepository;
import kr.gcare.persistence.worknote.WorkNoteSubjectType;
import org.springframework.stereotype.Component;

/** Work-note parties for a match request: the requesting user and the target caregiver (each with their own role), plus administrators. */
@Component
public class MatchRequestNoteSubjects implements WorkNoteSubjectResolver {
    private final MatchRequestRepository repository;
    public MatchRequestNoteSubjects(MatchRequestRepository repository){this.repository=repository;}
    @Override public WorkNoteSubjectType type(){return WorkNoteSubjectType.MATCH_REQUEST;}
    @Override public Subject find(String id) {
        Object[] parties=repository.parties(id);if(parties==null)return null;
        Map<String,String> roles=new HashMap<>();roles.put((String)parties[0],"USER");roles.put((String)parties[1],"CAREGIVER");
        return new Subject(MatchRequestService.caseKey(id),true,roles,true);
    }
}
