package kr.gcare.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import kr.gcare.persistence.statistics.OperationalStatisticsFilter;
import kr.gcare.persistence.statistics.OperationalStatisticsRepository;
import kr.gcare.security.AccessPolicy;
import kr.gcare.support.CodeLabels;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Operational statistics (ICARE-44/45), ADMIN only. The screen API and the CSV export use the same filter, the same metric map and the same
 * distribution rows. Definitions are in docs/operational-statistics.md; they are interim decisions (docs/policy-consultation.md section 9).
 *
 * <p>Scope: match requests created in the period (Asia/Seoul days, both ends inclusive) whose demand matches the optional region and care type.
 * A demand is counted once however many requests it has. A ratio is null when its denominator is 0. The two-hour care start buckets are
 * computed in Java from the stored epoch millis (no DB specific date function); more than {@code gcare.statistics.max-bucket-rows} rows
 * (default {@value #DEFAULT_MAX_BUCKET_ROWS}) are refused with 413 instead of being truncated.
 */
@Service @Transactional(readOnly=true)
public class OperationalStatisticsService {
    public static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    public static final int DEFAULT_MAX_BUCKET_ROWS=100000;
    public static final String INVALID_FILTER="INVALID_STATISTICS_FILTER";
    public static final List<String> DIMENSIONS=Collections.unmodifiableList(Arrays.asList("region","careType","timeBucket"));
    public static final List<String> EXPORT_HEADERS=Collections.unmodifiableList(Arrays.asList("구분","항목","값","수요 수","요청 수","코드"));
    private static final int MAX_CODE_LENGTH=64,BUCKET_HOURS=2;
    /** Korean CSV labels for sections, filter keys and metric keys; the raw key stays in the 코드 column. */
    private static final Map<String,String> EXPORT_LABELS=new HashMap<>();
    static {
        String[] pairs={"from","시작일","to","종료일","regionCode","지역","careType","돌봄 유형",
            "demandCount","수요 수","requestCount","요청 수","approvedRequestCount","승인된 요청 수","approvalRate","승인율",
            "confirmedDemandCount","확정된 수요 수","confirmationRate","확정률","autoCancelCount","자동 취소 수",
            "confirmedRequestCount","확정된 요청 수","activityReportCount","활동 실적 등록 수","activityReportRate","활동 실적 등록률",
            "reviewCount","후기 수","reviewRate","후기 작성률","satisfactionScoredCount","만족도 응답 수","averageSatisfaction","평균 만족도",
            "voucherClaimCount","바우처 청구 수","voucherClaimAmount","바우처 청구 금액(원)","voucherPaidAmount","바우처 지급 금액(원)"};
        for(int i=0;i<pairs.length;i+=2)EXPORT_LABELS.put(pairs[i],pairs[i+1]);
    }

    private final OperationalStatisticsRepository repository;private final AccessPolicy access;private final Environment environment;
    public OperationalStatisticsService(OperationalStatisticsRepository repository,AccessPolicy access,Environment environment){
        this.repository=repository;this.access=access;this.environment=environment;
    }

    public OperationalStatisticsFilter filter(String from,String to,String regionCode,String careType) {
        LocalDate fromDate=date(from),toDate=date(to);
        if(fromDate!=null&&toDate!=null&&fromDate.isAfter(toDate))throw invalid();
        return new OperationalStatisticsFilter(fromDate,toDate,fromDate==null?null:fromDate.atStartOfDay(ZONE).toInstant(),
            toDate==null?null:toDate.plusDays(1).atStartOfDay(ZONE).toInstant(),code(regionCode),code(careType));
    }

    public Map<String,Object> summary(Authentication auth,String from,String to,String regionCode,String careType) {
        requireAdmin(auth);
        OperationalStatisticsFilter filter=filter(from,to,regionCode,careType);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("filter",describe(filter));result.put("metrics",metrics(filter));
        return result;
    }

    public Map<String,Object> distribution(Authentication auth,String dimension,String from,String to,String regionCode,String careType) {
        requireAdmin(auth);
        if(!DIMENSIONS.contains(dimension))throw invalid();
        OperationalStatisticsFilter filter=filter(from,to,regionCode,careType);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("filter",describe(filter));result.put("dimension",dimension);result.put("items",distribution(filter,dimension));
        return result;
    }

    /** Long-format CSV rows: the filter, the summary metrics (empty cell for a null ratio) and every distribution. */
    public List<List<String>> exportRows(Authentication auth,String from,String to,String regionCode,String careType) {
        requireAdmin(auth);
        OperationalStatisticsFilter filter=filter(from,to,regionCode,careType);
        List<List<String>> rows=new ArrayList<>();
        for(Map.Entry<String,Object> entry:describe(filter).entrySet()) {
            Object value=entry.getValue();
            if(value!=null&&"regionCode".equals(entry.getKey()))value=CodeLabels.label("region",(String)value);
            if(value!=null&&"careType".equals(entry.getKey()))value=CodeLabels.label("careType",(String)value);
            rows.add(row("조회 조건",EXPORT_LABELS.get(entry.getKey()),value,null,null,entry.getKey()));
        }
        for(Map.Entry<String,Object> entry:metrics(filter).entrySet())rows.add(row("지표",EXPORT_LABELS.get(entry.getKey()),entry.getValue(),null,null,entry.getKey()));
        for(String dimension:DIMENSIONS)
            for(Map<String,Object> item:distribution(filter,dimension)) {
                String key=(String)item.get("key");
                String label="timeBucket".equals(dimension)?key:CodeLabels.label(dimension,key);
                rows.add(row("region".equals(dimension)?"지역별":"careType".equals(dimension)?"돌봄 유형별":"시간대별",label,null,item.get("demandCount"),item.get("requestCount"),key==null?"":key));
            }
        return rows;
    }

    private Map<String,Object> metrics(OperationalStatisticsFilter filter) {
        long[] counts=repository.requestCounts(filter);
        long demands=counts[0],requests=counts[1],approved=counts[2],autoCancel=counts[3],confirmedRequests=counts[4];
        long confirmedDemands=repository.confirmedDemandCount(filter),reports=repository.activityReportCount(filter),reviews=repository.reviewCount(filter);
        long[] scores=repository.satisfactionScores(filter),claims=repository.claimTotals(filter);
        Map<String,Object> metrics=new LinkedHashMap<>();
        metrics.put("demandCount",demands);metrics.put("requestCount",requests);
        metrics.put("approvedRequestCount",approved);metrics.put("approvalRate",ratio(approved,requests));
        metrics.put("confirmedDemandCount",confirmedDemands);metrics.put("confirmationRate",ratio(confirmedDemands,demands));
        metrics.put("autoCancelCount",autoCancel);
        metrics.put("confirmedRequestCount",confirmedRequests);
        metrics.put("activityReportCount",reports);metrics.put("activityReportRate",ratio(reports,confirmedRequests));
        metrics.put("reviewCount",reviews);metrics.put("reviewRate",ratio(reviews,confirmedRequests));
        metrics.put("satisfactionScoredCount",scores[1]);
        metrics.put("averageSatisfaction",scores[1]==0?null:BigDecimal.valueOf(scores[0]).divide(BigDecimal.valueOf(scores[1]),2,RoundingMode.HALF_UP).doubleValue());
        metrics.put("voucherClaimCount",claims[0]);metrics.put("voucherClaimAmount",claims[1]);metrics.put("voucherPaidAmount",repository.paidAmount(filter));
        return metrics;
    }

    private List<Map<String,Object>> distribution(OperationalStatisticsFilter filter,String dimension) {
        List<Map<String,Object>> items=new ArrayList<>();
        if("timeBucket".equals(dimension)) {
            Integer configured=environment.getProperty("gcare.statistics.max-bucket-rows",Integer.class);
            int limit=configured==null||configured<1?DEFAULT_MAX_BUCKET_ROWS:configured;
            List<Object[]> rows=repository.careStarts(filter,limit+1);
            if(rows.size()>limit)throw new OperationalStatisticsFailure(413,"STATISTICS_TOO_LARGE");
            int buckets=24/BUCKET_HOURS;
            List<Set<Object>> demands=new ArrayList<>();long[] requests=new long[buckets];
            for(int i=0;i<buckets;i++)demands.add(new HashSet<>());
            for(Object[] row:rows) {
                int bucket=Instant.ofEpochMilli(((Number)row[0]).longValue()).atZone(ZONE).getHour()/BUCKET_HOURS;
                demands.get(bucket).add(row[1]);requests[bucket]++;
            }
            for(int i=0;i<buckets;i++)items.add(item(String.format("%02d:00-%02d:00",i*BUCKET_HOURS,(i+1)*BUCKET_HOURS),demands.get(i).size(),requests[i]));
            return items;
        }
        for(Object[] row:repository.groupBy(filter,"region".equals(dimension)))items.add(item((String)row[0],((Number)row[1]).longValue(),((Number)row[2]).longValue()));
        Collections.sort(items,new Comparator<Map<String,Object>>() {
            @Override public int compare(Map<String,Object> a,Map<String,Object> b) {
                String x=(String)a.get("key"),y=(String)b.get("key");
                return x==null?(y==null?0:1):y==null?-1:x.compareTo(y);
            }
        });
        return items;
    }

    private static Map<String,Object> item(String key,long demands,long requests) {
        Map<String,Object> item=new LinkedHashMap<>();item.put("key",key);item.put("demandCount",demands);item.put("requestCount",requests);return item;
    }
    private static Map<String,Object> describe(OperationalStatisticsFilter filter) {
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("from",filter.fromDate==null?null:filter.fromDate.toString());value.put("to",filter.toDate==null?null:filter.toDate.toString());
        value.put("regionCode",filter.regionCode);value.put("careType",filter.careType);
        return value;
    }
    private static List<String> row(String section,Object label,Object value,Object demands,Object requests,String code) {
        return Arrays.asList(cell(section),cell(label),cell(value),cell(demands),cell(requests),cell(code));
    }
    /** Text cell; a leading formula character gets an apostrophe (same rule as the other CSV exports). */
    private static String cell(Object value){return value==null?"":AdminVoucherClaimService.spreadsheetSafe(String.valueOf(value));}
    private static Double ratio(long numerator,long denominator) {
        return denominator==0?null:BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator),4,RoundingMode.HALF_UP).doubleValue();
    }
    private static LocalDate date(String value) {
        if(value==null||value.trim().isEmpty())return null;
        try{return LocalDate.parse(value.trim());}catch(java.time.format.DateTimeParseException failure){throw invalid();}
    }
    private static String code(String value) {
        if(value==null||value.trim().isEmpty())return null;
        String trimmed=value.trim();
        if(trimmed.length()>MAX_CODE_LENGTH)throw invalid();
        return trimmed;
    }
    private static OperationalStatisticsFailure invalid(){return new OperationalStatisticsFailure(400,INVALID_FILTER);}
    private void requireAdmin(Authentication auth){if(!access.hasRole(auth,"ADMIN"))throw new OperationalStatisticsFailure(403,"ACCESS_DENIED");}
}
