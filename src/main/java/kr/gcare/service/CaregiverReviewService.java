package kr.gcare.service;

import java.util.*;
import kr.gcare.persistence.review.*;
import kr.gcare.security.*;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional(readOnly=true)
public class CaregiverReviewService {
    private final CaregiverReviewRepository repository;
    private final AccessPolicy access;
    private final ConsentService consents;
    private final Environment environment;
    public CaregiverReviewService(CaregiverReviewRepository repository,AccessPolicy access,ConsentService consents,Environment environment) {
        this.repository=repository;this.access=access;this.consents=consents;this.environment=environment;
    }
    private void uuid(String id) {
        if(id==null||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new ReviewDecisionFailure(400,"INVALID_REVIEW_DECISION_IDENTIFIER");
    }
    private String owner(Authentication auth,String source) {
        if(!access.hasRole(auth,"CAREGIVER"))throw new ReviewDecisionFailure(403,"ACCESS_DENIED");
        String id=((MemberPrincipal)auth.getPrincipal()).getMemberId();if(id.length()>255)throw new ReviewDecisionFailure(400,"INVALID_MEMBER_ID");
        consents.requireRequiredConsents(auth);uuid(source);
        if(!repository.ownsSubmission(id,source))throw new ReviewDecisionFailure(404,"PROFILE_SUBMISSION_NOT_FOUND");return id;
    }
    private String policyVersion() {
        String value=environment.getProperty("gcare.review.owner-results-policy-version");return value!=null&&value.matches("[A-Za-z0-9_-]{1,64}")?value:null;
    }
    public Map<String,Object> policy(Authentication auth,String source) {
        owner(auth,source);Map<String,Object> result=new LinkedHashMap<>();String version=policyVersion();
        result.put("resultsAvailable",version!=null);result.put("policyVersion",version);result.put("reasonAvailable",false);return result;
    }
    private void readable(String owner,String source) {
        if(policyVersion()==null)throw new ReviewDecisionFailure(503,"OWNER_REVIEW_RESULTS_POLICY_UNAVAILABLE");
        if(repository.invalidReferences(owner,source))throw new ReviewDecisionFailure(503,"REVIEW_CREDENTIAL_REFERENCE_INVALID");
    }
    public Map<String,Object> list(Authentication auth,String source,int page,int size,String query,String result,String code,String sort,String view) {
        String owner=owner(auth,source);readable(owner,source);
        if(page<0||page>1000000||size<1||size>100)throw new ReviewDecisionFailure(400,"INVALID_REVIEW_DECISION_PAGE");
        CaregiverReviewSearch search=search(query,result,code,sort,view);List<Map<String,Object>> items=new ArrayList<>();
        for(Object[] row:repository.metadata(owner,source,search,null,page,size))items.add(item(row));
        Map<String,Object> response=new LinkedHashMap<>();response.put("items",items);response.put("total",repository.count(owner,source,search));
        response.put("page",page);response.put("size",size);response.put("view",view);response.put("resultsPolicyVersion",policyVersion());response.put("reasonAvailable",false);return response;
    }
    public Map<String,Object> detail(Authentication auth,String source,String id) {
        String owner=owner(auth,source);uuid(id);readable(owner,source);
        List<Object[]> rows=repository.metadata(owner,source,search("","","","decidedAt,desc","HISTORY"),id,0,1);
        if(rows.isEmpty())throw new ReviewDecisionFailure(404,"REVIEW_DECISION_NOT_FOUND");
        Map<String,Object> result=item(rows.get(0));result.put("current",repository.current(owner,source,id));result.put("resultsPolicyVersion",policyVersion());return result;
    }
    private CaregiverReviewSearch search(String query,String result,String code,String sort,String view) {
        try{return new CaregiverReviewSearch(query,result,code,sort,view);}catch(IllegalArgumentException failure){throw new ReviewDecisionFailure(400,"INVALID_REVIEW_DECISION_SEARCH");}
    }
    private Map<String,Object> item(Object[] row) {
        String[] names={"decisionId","submissionId","categoryPublicationId","categoryCode","categoryName","targetKind","credentialId","documentType","documentVersion","decisionNo","result","validFrom","validTo","decidedAt"};
        Map<String,Object> item=new LinkedHashMap<>();for(int n=0;n<names.length;n++)item.put(names[n],row[n]);item.put("reasonAvailable",false);return item;
    }
}
