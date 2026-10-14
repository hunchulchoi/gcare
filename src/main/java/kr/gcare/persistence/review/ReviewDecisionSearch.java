package kr.gcare.persistence.review;

import java.util.*;
import javax.persistence.criteria.*;

public class ReviewDecisionSearch {
    public final String query,result,code,sort,publicationId,credentialId;
    public final boolean descending;
    public ReviewDecisionSearch(String query,String result,String code,String sort,String publicationId,String credentialId) {
        if(query==null||query.length()>128||result==null||!Arrays.asList("","APPROVE","SUPPLEMENT","REJECT").contains(result)
                ||code==null||!code.isEmpty()&&!code.matches("[A-Za-z0-9_-]{1,64}"))throw new IllegalArgumentException();
        String[] order=sort==null?new String[0]:sort.split(",",-1);
        if(order.length!=2||!Arrays.asList("decisionNo","decidedAt","result","reviewerMemberId").contains(order[0])
                ||!Arrays.asList("asc","desc").contains(order[1]))throw new IllegalArgumentException();
        this.query=query.trim();this.result=result;this.code=code;this.sort=order[0];descending="desc".equals(order[1]);
        for(String id:Arrays.asList(publicationId,credentialId))if(id==null||!id.isEmpty()&&!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IllegalArgumentException();
        this.publicationId=publicationId;this.credentialId=credentialId;
    }
    public Predicate[] conditions(CriteriaBuilder b,Root<ReviewDecision> r,String submission) {
        List<Predicate> predicates=new ArrayList<>();predicates.add(b.equal(r.get("submission").get("submissionId"),submission));
        if(!result.isEmpty())predicates.add(b.equal(r.get("result"),result));
        if(!code.isEmpty())predicates.add(b.equal(r.get("publication").get("category").get("code"),code));
        if(!publicationId.isEmpty())predicates.add(b.equal(r.get("publication").get("publicationId"),publicationId));
        if(!credentialId.isEmpty())predicates.add(b.equal(r.get("credential").get("credentialId"),credentialId));
        if(!query.isEmpty()) {
            String pattern="%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            predicates.add(b.or(b.like(b.lower(r.get("reviewerMemberId")),pattern,'!'),
                b.like(b.lower(r.get("publication").get("category").get("code")),pattern,'!'),
                b.like(b.lower(r.get("decisionId")),pattern,'!')));
        }
        return predicates.toArray(new Predicate[0]);
    }
}
