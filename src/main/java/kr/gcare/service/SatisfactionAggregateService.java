package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.satisfaction.SatisfactionReviewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Batch satisfaction summaries per caregiver for profile, search and favorites (ICARE-35). One grouped query per 500 caregivers; no review text is read. */
@Service @Transactional(readOnly=true)
public class SatisfactionAggregateService {
    private final SatisfactionReviewRepository reviews;
    private final SatisfactionAggregatePolicy policy;
    public SatisfactionAggregateService(SatisfactionReviewRepository reviews,SatisfactionAggregatePolicy policy){this.reviews=reviews;this.policy=policy;}
    /** Returns an entry for every requested caregiver, including those without reviews. */
    public Map<String,SatisfactionSummary> summaries(Collection<String> caregiverIds) {
        Map<String,SatisfactionSummary> result=new HashMap<>();
        for(String id:caregiverIds)result.put(id,policy.summarize(0,0));
        if(caregiverIds.isEmpty())return result;
        for(Object[] row:reviews.aggregates(new HashSet<>(caregiverIds)))
            result.put((String)row[0],policy.summarize(((Number)row[1]).longValue(),((Number)row[2]).longValue()));
        return result;
    }
    public SatisfactionSummary summary(String caregiverId){return summaries(Collections.singleton(caregiverId)).get(caregiverId);}
}
