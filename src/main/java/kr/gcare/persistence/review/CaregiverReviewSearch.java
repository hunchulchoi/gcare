package kr.gcare.persistence.review;

import java.util.*;
import javax.persistence.criteria.*;

public class CaregiverReviewSearch {
    public final String query,result,code,sort,view;
    public final boolean descending;
    public CaregiverReviewSearch(String query,String result,String code,String sort,String view) {
        if(query==null||query.length()>128||result==null||!Arrays.asList("","APPROVE","SUPPLEMENT","REJECT").contains(result)
                ||code==null||!code.isEmpty()&&!code.matches("[A-Za-z0-9_-]{1,64}")||!Arrays.asList("CURRENT","HISTORY").contains(view))throw new IllegalArgumentException();
        String[] order=sort==null?new String[0]:sort.split(",",-1);
        if(order.length!=2||!Arrays.asList("decisionNo","decidedAt","result").contains(order[0])||!Arrays.asList("asc","desc").contains(order[1]))throw new IllegalArgumentException();
        this.query=query.trim();this.result=result;this.code=code;this.view=view;this.sort=order[0];descending="desc".equals(order[1]);
    }
    public static Predicate latest(CriteriaBuilder b,AbstractQuery<?> query,Root<ReviewDecision> r) {
        Subquery<Integer> newer=query.subquery(Integer.class);Root<ReviewDecision> n=newer.from(ReviewDecision.class);
        newer.select(b.literal(1)).where(b.equal(n.get("submission"),r.get("submission")),b.equal(n.get("itemKey"),r.get("itemKey")),b.greaterThan(n.<Long>get("decisionNo"),r.<Long>get("decisionNo")));
        return b.not(b.exists(newer));
    }
    public Predicate[] conditions(CriteriaBuilder b,AbstractQuery<?> query,Root<ReviewDecision> r,String source,String owner) {
        List<Predicate> result=new ArrayList<>();result.add(b.equal(r.get("submission").get("submissionId"),source));result.add(b.equal(r.get("submission").get("working").get("memberId"),owner));
        if("CURRENT".equals(view))result.add(latest(b,query,r));
        if(!this.result.isEmpty())result.add(b.equal(r.get("result"),this.result));
        if(!code.isEmpty())result.add(b.equal(r.get("publication").get("category").get("code"),code));
        if(!this.query.isEmpty()) {
            String pattern="%"+this.query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            result.add(b.or(b.like(b.lower(r.get("publication").get("category").get("code")),pattern,'!'),
                b.like(b.lower(r.get("publication").get("name")),pattern,'!'),b.like(b.lower(r.get("decisionId")),pattern,'!')));
        }
        return result.toArray(new Predicate[0]);
    }
}
