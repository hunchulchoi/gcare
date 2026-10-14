package kr.gcare.persistence.profile;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import javax.persistence.criteria.*;

public class AdminSubmissionSearch {
    private final String query,memberId,policyVersion;
    private final Date from,before;
    public final String sort;
    public final boolean descending;

    public AdminSubmissionSearch(String query,String memberId,String policyVersion,String submittedFrom,String submittedBefore,String sort) {
        query=query==null?"":query;memberId=memberId==null?"":memberId;policyVersion=policyVersion==null?"":policyVersion;
        sort=sort==null?"submittedAt,desc":sort;
        this.query=query;this.memberId=memberId;this.policyVersion=policyVersion;
        String[] order=sort.split(",",-1);
        if(query.length()>64||memberId.length()>255||!memberId.equals(memberId.trim())
                ||!policyVersion.matches("[A-Za-z0-9_-]{0,64}")||order.length!=2
                ||!Arrays.asList("memberId","submissionNo","sourceRevision","submittedAt","policyVersion").contains(order[0])
                ||!("asc".equals(order[1])||"desc".equals(order[1])))
            throw new IllegalArgumentException("Invalid administrative submission search");
        this.sort=order[0];descending="desc".equals(order[1]);
        from=date(submittedFrom);before=date(submittedBefore);
        if(from!=null&&before!=null&&!from.before(before))throw new IllegalArgumentException("Invalid submission period");
    }
    private Date date(String value) {
        if(value==null||value.isEmpty())return null;
        if(!value.matches("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new IllegalArgumentException("Invalid submission date");
        try { return Date.from(LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC)); }
        catch(java.time.DateTimeException failure) { throw new IllegalArgumentException("Invalid submission date"); }
    }
    public Predicate[] conditions(CriteriaBuilder builder,Root<CaregiverProfileRevision> root) {
        List<Predicate> result=new ArrayList<>();
        if(!memberId.isEmpty())result.add(builder.equal(root.get("working").get("memberId"),memberId));
        if(!policyVersion.isEmpty())result.add(builder.equal(root.get("policyVersion"),policyVersion));
        if(from!=null)result.add(builder.greaterThanOrEqualTo(root.<Date>get("submittedAt"),from));
        if(before!=null)result.add(builder.lessThan(root.<Date>get("submittedAt"),before));
        if(!query.isEmpty()) {
            String text="%"+query.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            result.add(builder.or(builder.like(builder.lower(root.get("submissionId")),text,'!'),
                builder.like(builder.lower(root.get("working").get("memberId")),text,'!'),
                builder.like(builder.lower(root.get("policyVersion")),text,'!')));
        }
        return result.toArray(new Predicate[0]);
    }
}
