package kr.gcare.persistence.review;

import java.util.*;
import javax.persistence.criteria.*;

public class ReviewCategorySearch {
    public final String query,filter,status,sort;
    public final boolean descending;
    private final boolean history;
    public ReviewCategorySearch(String query,String filter,String status,String sort,boolean history) {
        this.query=query==null?"":query;this.filter=filter==null?"":filter;this.status=status==null?"ALL":status;this.history=history;
        String[] order=(sort==null?(history?"revision,desc":"code,asc"):sort).split(",",-1);
        if(this.query.length()>64||!this.filter.isEmpty()&&!(history?Arrays.asList("CREATED","UPDATED","ARCHIVED","PUBLISHED"):Arrays.asList("PROFILE","CREDENTIAL","OTHER")).contains(this.filter)
                ||!Arrays.asList("DRAFT","APPLIED","ARCHIVED","ALL").contains(this.status)||order.length!=2
                ||!(history?Arrays.asList("revision","occurredAt","action"):Arrays.asList("code","name","targetKind","updatedAt")).contains(order[0])
                ||!("asc".equals(order[1])||"desc".equals(order[1])))throw new IllegalArgumentException("Invalid category search");
        this.sort=order[0];descending="desc".equals(order[1]);
    }
    public Predicate[] conditions(CriteriaBuilder b,Root<?> r,String code) {
        List<Predicate> result=new ArrayList<>();
        if(history)result.add(b.equal(r.get("category").get("code"),code));
        if(!filter.isEmpty())result.add(b.equal(r.get(history?"action":"targetKind"),filter));
        if(!"ALL".equals(status)) {
            if(history)result.add(b.equal(r.get("status"),status));
            else if("ARCHIVED".equals(status))result.add(b.isNotNull(r.get("archivedAt")));
            else { result.add(b.isNull(r.get("archivedAt")));result.add(b.equal(r.get("active"),"APPLIED".equals(status))); }
        }
        if(!query.isEmpty()) {
            String text="%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            result.add(b.or(b.like(b.lower(r.get("name")),text,'!'),b.like(b.lower(r.get(history?"actorMemberId":"code")),text,'!')));
        }
        return result.toArray(new Predicate[0]);
    }
}
