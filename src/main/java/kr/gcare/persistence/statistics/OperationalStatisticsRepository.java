package kr.gcare.persistence.statistics;

import java.util.*;
import javax.persistence.*;
import org.springframework.stereotype.Repository;

/**
 * Read-only aggregates for the operational statistics (ICARE-44/45). Every query selects the match requests of one filter
 * ("scope": created in the period, demand in the region and care type) with bound parameters only; no DB specific function is used.
 */
@Repository
public class OperationalStatisticsRepository {
    private static final String NOT_CANCELLED="c.status<>'CANCELLED'";
    @PersistenceContext private EntityManager entityManager;

    /** from/join/where of the filter with the given aliases. */
    private static String scope(String request,String demand,OperationalStatisticsFilter filter) {
        StringBuilder text=new StringBuilder(" from MatchRequest "+request+" join "+request+".demand "+demand+" where 1=1");
        if(filter.from!=null)text.append(" and ").append(request).append(".createdAt>=:from");
        if(filter.to!=null)text.append(" and ").append(request).append(".createdAt<:to");
        if(filter.regionCode!=null)text.append(" and ").append(demand).append(".regionCode=:regionCode");
        if(filter.careType!=null)text.append(" and ").append(demand).append(".careType=:careType");
        return text.toString();
    }
    /** True when the request's MatchEvent history ever moved it to the status, even if it was cancelled afterwards (policy-consultation section 9). */
    private static String reached(String request,String status) {
        return "exists (select e.eventId from MatchEvent e where e.request="+request+" and e.toStatus='"+status+"')";
    }
    private static String requestIds(OperationalStatisticsFilter filter){return "(select sm.matchRequestId"+scope("sm","sd",filter)+")";}
    private static <T> TypedQuery<T> bind(TypedQuery<T> query,OperationalStatisticsFilter filter) {
        if(filter.from!=null)query.setParameter("from",Date.from(filter.from),TemporalType.TIMESTAMP);
        if(filter.to!=null)query.setParameter("to",Date.from(filter.to),TemporalType.TIMESTAMP);
        if(filter.regionCode!=null)query.setParameter("regionCode",filter.regionCode);
        if(filter.careType!=null)query.setParameter("careType",filter.careType);
        return query;
    }
    private static long number(Object value){return value==null?0L:((Number)value).longValue();}

    /** demandCount, requestCount, approvedRequestCount (history), autoCancelCount, confirmedRequestCount. */
    public long[] requestCounts(OperationalStatisticsFilter filter) {
        Object[] row=bind(entityManager.createQuery("select count(distinct d.demandId),count(m),"
            +"sum(case when "+reached("m","APPROVED")+" then 1 else 0 end),"
            +"sum(case when m.cancelCause='AUTO_CANCEL' then 1 else 0 end),"
            +"sum(case when m.status='CONFIRMED' then 1 else 0 end)"+scope("m","d",filter),Object[].class),filter).getSingleResult();
        long[] result=new long[row.length];
        for(int i=0;i<row.length;i++)result[i]=number(row[i]);
        return result;
    }
    public long confirmedDemandCount(OperationalStatisticsFilter filter) {
        return bind(entityManager.createQuery("select count(distinct d.demandId)"+scope("m","d",filter)+" and "+reached("m","CONFIRMED"),Long.class),filter).getSingleResult();
    }
    public long activityReportCount(OperationalStatisticsFilter filter) {
        return bind(entityManager.createQuery("select count(a) from ActivityReport a where a.matchRequestId in "+requestIds(filter),Long.class),filter).getSingleResult();
    }
    public long reviewCount(OperationalStatisticsFilter filter) {
        return bind(entityManager.createQuery("select count(r) from SatisfactionReview r where r.matchRequestId in "+requestIds(filter),Long.class),filter).getSingleResult();
    }
    /** Sum of scores and number of scored reviews: completed reviews marked USED. */
    public long[] satisfactionScores(OperationalStatisticsFilter filter) {
        Object[] row=bind(entityManager.createQuery("select sum(r.score),count(r) from SatisfactionReview r where r.usageFlag='USED' and r.completed=:done and r.score is not null "
            +"and r.matchRequestId in "+requestIds(filter),Object[].class),filter).setParameter("done",Boolean.TRUE).getSingleResult();
        return new long[]{number(row[0]),number(row[1])};
    }
    /** Non-cancelled claims with at least one item of the scope: claim count and the sum of those items' line amounts. */
    public long[] claimTotals(OperationalStatisticsFilter filter) {
        Object[] row=bind(entityManager.createQuery("select count(distinct c.claimId),sum(i.lineAmount) from VoucherClaimItem i,VoucherClaim c where i.claimId=c.claimId and "
            +NOT_CANCELLED+" and i.matchRequestId in "+requestIds(filter),Object[].class),filter).getSingleResult();
        return new long[]{number(row[0]),number(row[1])};
    }
    /** Amount of the effective (highest sequence) payout of each non-cancelled claim that has an item in the scope. */
    public long paidAmount(OperationalStatisticsFilter filter) {
        return number(bind(entityManager.createQuery("select sum(p.amount) from VoucherPayout p where p.sequenceNo=(select max(q.sequenceNo) from VoucherPayout q where q.claimId=p.claimId) "
            +"and p.claimId in (select i.claimId from VoucherClaimItem i,VoucherClaim c where i.claimId=c.claimId and "+NOT_CANCELLED+" and i.matchRequestId in "+requestIds(filter)+")",Long.class),filter).getSingleResult());
    }
    /** key (null when unspecified), demandCount, requestCount per demand column value. */
    public List<Object[]> groupBy(OperationalStatisticsFilter filter,boolean region) {
        String column="d."+(region?"regionCode":"careType");
        return bind(entityManager.createQuery("select "+column+",count(distinct d.demandId),count(m)"+scope("m","d",filter)+" group by "+column,Object[].class),filter).getResultList();
    }
    /** At most {@code limit} rows of (care start epoch millis, demand id); the caller compares the size with its own cap. */
    public List<Object[]> careStarts(OperationalStatisticsFilter filter,int limit) {
        return bind(entityManager.createQuery("select m.careStartAt,d.demandId"+scope("m","d",filter),Object[].class),filter).setMaxResults(limit).getResultList();
    }
}
