package kr.gcare.persistence.review;

import java.util.*;
import javax.persistence.criteria.*;

public class ReviewExpirySearch {
    public final String query,validToFrom,validToTo,sort;
    public final boolean descending;
    public ReviewExpirySearch(String query,String validToFrom,String validToTo,String sort) {
        if(query==null||query.length()>128||validToFrom==null||validToTo==null
                ||!validToFrom.matches("\\d{4}-\\d{2}-\\d{2}")||!validToTo.matches("\\d{4}-\\d{2}-\\d{2}")
                ||validToTo.compareTo(validToFrom)<0)throw new IllegalArgumentException();
        String[] order=sort==null?new String[0]:sort.split(",",-1);
        if(order.length!=2||!Arrays.asList("validTo","decidedAt","memberId").contains(order[0])
                ||!Arrays.asList("asc","desc").contains(order[1]))throw new IllegalArgumentException();
        this.query=query.trim();this.validToFrom=validToFrom;this.validToTo=validToTo;this.sort=order[0];descending="desc".equals(order[1]);
    }
    public Predicate[] conditions(CriteriaBuilder b,AbstractQuery<?> query,Root<ReviewDecision> r) {
        List<Predicate> result=new ArrayList<>();
        result.add(b.equal(r.get("result"),"APPROVE"));
        result.add(b.isNotNull(r.get("validTo")));
        result.add(CaregiverReviewSearch.latest(b,query,r));
        result.add(b.greaterThanOrEqualTo(r.<String>get("validTo"),validToFrom));
        result.add(b.lessThanOrEqualTo(r.<String>get("validTo"),validToTo));
        if(!this.query.isEmpty()) {
            String pattern="%"+this.query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            result.add(b.like(b.lower(r.get("submission").get("working").get("memberId")),pattern,'!'));
        }
        return result.toArray(new Predicate[0]);
    }
}
