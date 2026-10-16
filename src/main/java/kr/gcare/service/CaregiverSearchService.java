package kr.gcare.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import kr.gcare.persistence.calendar.CaregiverSearchRepository;
import kr.gcare.persistence.favorite.FavoriteCaregiverRepository;
import kr.gcare.persistence.match.MatchRequestRepository;
import kr.gcare.persistence.profile.*;
import kr.gcare.persistence.visibility.*;
import kr.gcare.security.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * USER-facing caregiver search over the approved public read model (ICARE-19).
 * Development assumptions: the pool is every currently approved caregiver (one batch rule shared with match eligibility) with a current public
 * publication; public fields are encrypted at rest, so filters and sorts run in memory over the decrypted public fields of that pool, which is
 * capped at {@link #POOL_LIMIT} caregivers (above it the search is refused instead of silently truncated). Every filter is a required (AND)
 * condition; there is no weighted score. A filter on a field outside the current visibility rule matches nothing.
 */
@Service @Transactional(readOnly=true)
public class CaregiverSearchService {
    public static final int POOL_LIMIT=1000;
    private static final long MIN_EPOCH=-62135596800000L,MAX_EPOCH=253402300799999L;
    private static final String UUID_PATTERN="[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final Map<String,String> FILTER_FIELDS=new LinkedHashMap<>();
    static {
        FILTER_FIELDS.put("regionCode","regionCodes");FILTER_FIELDS.put("careType","careTypes");FILTER_FIELDS.put("qualification","qualifications");
        FILTER_FIELDS.put("ageBand","availableAgeBands");FILTER_FIELDS.put("maxHourlyRate","desiredHourlyRate");
    }
    private final CaregiverApprovalService approval;
    private final CaregiverProfilePublicRepository publications;
    private final CaregiverSearchRepository availability;
    private final MatchRequestRepository matches;
    private final ProfileVisibilityRepository rules;
    private final SensitiveFieldCipher cipher;
    private final AccessPolicy access;
    private final ConsentService consents;
    private final FavoriteCaregiverRepository favorites;
    private final SatisfactionAggregateService satisfaction;
    @org.springframework.beans.factory.annotation.Autowired private MemberLabels labels;
    private final ObjectMapper json=new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    public CaregiverSearchService(CaregiverApprovalService approval,CaregiverProfilePublicRepository publications,CaregiverSearchRepository availability,
            MatchRequestRepository matches,ProfileVisibilityRepository rules,SensitiveFieldCipher cipher,AccessPolicy access,ConsentService consents,FavoriteCaregiverRepository favorites,SatisfactionAggregateService satisfaction) {
        this.approval=approval;this.publications=publications;this.availability=availability;this.matches=matches;this.rules=rules;this.cipher=cipher;
        this.access=access;this.consents=consents;this.favorites=favorites;this.satisfaction=satisfaction;
    }

    private static final class Row {
        String id;Date publishedAt;Map<String,Object> fields;String validUntil;String availability="NOT_REQUESTED";BigDecimal rate;boolean declared;SatisfactionSummary satisfaction;
    }

    public Map<String,Object> search(Authentication auth,Map<String,String> params) {
        if(!access.hasRole(auth,"USER"))throw new CaregiverPublicProfileFailure(403,"ACCESS_DENIED");
        String owner=((MemberPrincipal)auth.getPrincipal()).getMemberId();consents.requireRequiredConsents(auth);
        int page=integer(params.get("page"),0,0,1000000,"INVALID_CAREGIVER_PAGE"),size=integer(params.get("size"),20,1,100,"INVALID_CAREGIVER_PAGE");
        String sort=params.get("sort");if(sort==null||sort.isEmpty())sort="publishedAt,desc";
        if(!sort.matches("(publishedAt|hourlyRate|availability|rating),(asc|desc)"))throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_SORT");
        String sortField=sort.substring(0,sort.indexOf(','));boolean descending=sort.endsWith(",desc");
        String q=text(params.get("q"),100),region=text(params.get("regionCode"),64),careType=text(params.get("careType"),64),
            qualification=text(params.get("qualification"),64),ageBand=text(params.get("ageBand"),64);
        BigDecimal maxRate=rate(params.get("maxHourlyRate"));
        boolean declaredOnly=bool(params.get("declaredAvailable"));
        boolean favoriteOnly=bool(params.get("favoriteOnly"));Set<String> saved=favorites.caregiverIds(owner);
        Long start=epoch(params.get("careStartAt")),end=epoch(params.get("careEndAt"));
        String snapshotId=params.get("demandSnapshotId");Map<String,Object> demandSlots=null;Set<String> requested=Collections.emptySet();
        if((start==null)!=(end==null)||start!=null&&end<=start)throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_PERIOD");
        if(snapshotId!=null&&!snapshotId.isEmpty()) {
            if(!snapshotId.matches(UUID_PATTERN))throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_FILTER");
            List<Object[]> source=matches.snapshot(snapshotId,owner);
            if(source.isEmpty())throw new CaregiverPublicProfileFailure(404,"DEMAND_SNAPSHOT_NOT_FOUND");
            long[] schedule=schedule((String)source.get(0)[1]);
            if(start==null){start=schedule[0];end=schedule[1];}
            requested=new HashSet<>();demandSlots=slots(snapshotId,schedule,requested);
        }
        if((declaredOnly||"availability".equals(sortField))&&start==null)throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_PERIOD");
        ProfileVisibilityRule rule=rules.current(false);
        Set<String> visible=rule==null?Collections.<String>emptySet():new HashSet<>(rule.getVisibleFields());
        if("hourlyRate".equals(sortField)&&!visible.contains("desiredHourlyRate"))throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_SORT");

        Map<String,CaregiverApprovalService.Approval> approved=approval.currentApprovals();
        Map<String,String> memberBySubmission=new HashMap<>();
        for(Map.Entry<String,CaregiverApprovalService.Approval> entry:approved.entrySet())memberBySubmission.put(entry.getValue().getSubmissionId(),entry.getKey());
        Map<String,CaregiverProfilePublic> latest=publications.latestForSubmissions(memberBySubmission.keySet());
        if(latest.size()>POOL_LIMIT)throw new CaregiverPublicProfileFailure(503,"CAREGIVER_SEARCH_POOL_LIMIT");
        List<Row> rows=new ArrayList<>();
        for(CaregiverProfilePublic publication:latest.values()) {
            String id=memberBySubmission.get(publication.getSubmissionId());
            if(id==null||id.equals(owner)||favoriteOnly&&!saved.contains(id))continue;
            Row row=new Row();row.id=id;row.publishedAt=publication.getPublishedAt();row.validUntil=approved.get(id).getValidUntil();
            row.fields=read(cipher.decrypt(publication.getFields(),publication.getPublicId(),id,"publicProfileFields"));
            Object value=row.fields.get("desiredHourlyRate");row.rate=value instanceof Number?new BigDecimal(value.toString()):null;
            if(matches(row,q,region,careType,qualification,ageBand,maxRate))rows.add(row);
        }
        if(start!=null)applyAvailability(rows,start,end,declaredOnly);
        if("rating".equals(sortField))attachSatisfaction(rows);
        Collections.sort(rows,comparator(sortField,descending));
        List<Map<String,Object>> items=new ArrayList<>();
        List<Row> pageRows=rows.subList(Math.min(rows.size(),page*size),Math.min(rows.size(),page*size+size));
        attachSatisfaction(pageRows);
        List<String> pageIds=new ArrayList<>();for(Row row:pageRows)pageIds.add(row.id);
        Map<String,String> names=labels.names(pageIds);int ordinal=page*size;
        for(Row row:pageRows) {
            ordinal++;
            Map<String,Object> item=new LinkedHashMap<>();item.put("caregiverId",row.id);item.put("displayLabel",MemberLabels.label(names.get(row.id),"돌보미",ordinal));item.put("publishedAt",row.publishedAt.getTime());
            item.put("fields",row.fields);Map<String,Object> badge=new LinkedHashMap<>();badge.put("validUntil",row.validUntil);item.put("approval",badge);
            item.put("availability",row.availability);item.put("favorite",saved.contains(row.id));item.put("satisfaction",row.satisfaction.toView());if(demandSlots!=null)item.put("alreadyRequested",requested.contains(row.id));
            items.add(item);
        }
        Map<String,Object> result=new LinkedHashMap<>();result.put("items",items);result.put("total",rows.size());result.put("page",page);result.put("size",size);
        result.put("sortBasis",sortBasis(sortField,descending));
        List<String> filterable=new ArrayList<>();for(Map.Entry<String,String> entry:FILTER_FIELDS.entrySet())if(visible.contains(entry.getValue()))filterable.add(entry.getKey());
        result.put("filterableFields",filterable);result.put("sortableFields",visible.contains("desiredHourlyRate")?Arrays.asList("publishedAt","hourlyRate","availability","rating"):Arrays.asList("publishedAt","availability","rating"));
        if(start!=null){Map<String,Object> period=new LinkedHashMap<>();period.put("careStartAt",start);period.put("careEndAt",end);result.put("period",period);}
        if(demandSlots!=null)result.put("demandSlots",demandSlots);
        return result;
    }

    /** One grouped query for all given rows (no per-row lookup); rows that already have a summary are kept. */
    private void attachSatisfaction(List<Row> rows) {
        List<String> ids=new ArrayList<>();for(Row row:rows)if(row.satisfaction==null)ids.add(row.id);
        if(ids.isEmpty())return;
        Map<String,SatisfactionSummary> summaries=satisfaction.summaries(ids);
        for(Row row:rows)if(row.satisfaction==null)row.satisfaction=summaries.get(row.id);
    }
    private boolean matches(Row row,String q,String region,String careType,String qualification,String ageBand,BigDecimal maxRate) {
        if(region!=null&&!list(row.fields.get("regionCodes")).contains(region))return false;
        if(careType!=null&&!list(row.fields.get("careTypes")).contains(careType))return false;
        if(qualification!=null&&!list(row.fields.get("qualifications")).contains(qualification))return false;
        if(ageBand!=null&&!list(row.fields.get("availableAgeBands")).contains(ageBand))return false;
        if(maxRate!=null&&(row.rate==null||row.rate.compareTo(maxRate)>0))return false;
        if(q!=null) {
            String needle=q.toLowerCase(Locale.ROOT);boolean hit=row.id.toLowerCase(Locale.ROOT).contains(needle);
            Object intro=row.fields.get("selfIntroduction");if(intro instanceof String&&((String)intro).toLowerCase(Locale.ROOT).contains(needle))hit=true;
            for(String field:Arrays.asList("qualifications","experiences"))for(String value:list(row.fields.get(field)))if(value.toLowerCase(Locale.ROOT).contains(needle))hit=true;
            if(!hit)return false;
        }
        return true;
    }
    /** Removes caregivers with an overlapping BLOCKED slot or CONFIRMED match; marks DECLARED when AVAILABLE slots cover the whole period. */
    private void applyAvailability(List<Row> rows,long start,long end,boolean declaredOnly) {
        Set<String> confirmed=availability.confirmedCaregivers(start,end);List<String> ids=new ArrayList<>();for(Row row:rows)ids.add(row.id);
        Set<String> blocked=new HashSet<>();Map<String,List<long[]>> open=new HashMap<>();
        for(Object[] slot:availability.slots(ids,start,end)) {
            String member=(String)slot[0];
            if("BLOCKED".equals(slot[1]))blocked.add(member);
            else if("AVAILABLE".equals(slot[1]))open.computeIfAbsent(member,key->new ArrayList<>()).add(new long[]{((Number)slot[2]).longValue(),((Number)slot[3]).longValue()});
        }
        for(Iterator<Row> it=rows.iterator();it.hasNext();) {
            Row row=it.next();
            if(blocked.contains(row.id)||confirmed.contains(row.id)){it.remove();continue;}
            row.declared=covers(open.get(row.id),start,end);row.availability=row.declared?"DECLARED":"NOT_DECLARED";
            if(declaredOnly&&!row.declared)it.remove();
        }
    }
    private boolean covers(List<long[]> intervals,long start,long end) {
        if(intervals==null)return false;
        Collections.sort(intervals,(a,b)->Long.compare(a[0],b[0]));long cursor=start;
        for(long[] interval:intervals)if(interval[0]<=cursor&&interval[1]>cursor)cursor=interval[1];
        return cursor>=end;
    }
    private Comparator<Row> comparator(String field,boolean descending) {
        Comparator<Row> byId=(a,b)->a.id.compareTo(b.id);Comparator<Row> primary;
        if("hourlyRate".equals(field))
            primary=(a,b)->a.rate==null?(b.rate==null?0:1):b.rate==null?-1:descending?b.rate.compareTo(a.rate):a.rate.compareTo(b.rate);
        else if("rating".equals(field))
            primary=(a,b)->a.satisfaction.getAverage()==null?(b.satisfaction.getAverage()==null?0:1):b.satisfaction.getAverage()==null?-1
                :descending?b.satisfaction.getAverage().compareTo(a.satisfaction.getAverage()):a.satisfaction.getAverage().compareTo(b.satisfaction.getAverage());
        else if("availability".equals(field))
            primary=(a,b)->descending?Boolean.compare(b.declared,a.declared):Boolean.compare(a.declared,b.declared);
        else primary=(a,b)->descending?b.publishedAt.compareTo(a.publishedAt):a.publishedAt.compareTo(b.publishedAt);
        return primary.thenComparing(byId);
    }
    private Map<String,Object> sortBasis(String field,boolean descending) {
        Map<String,Object> basis=new LinkedHashMap<>();basis.put("field",field);basis.put("direction",descending?"desc":"asc");basis.put("tieBreaker","caregiverId asc");
        String description="publishedAt".equals(field)?"공개 프로필 발행 시각 "+(descending?"최신순":"오래된순")
            :"hourlyRate".equals(field)?"희망 시급 "+(descending?"높은순":"낮은순")+" (시급 미공개 인력은 마지막)"
            :"rating".equals(field)?"평균 만족도 "+(descending?"높은순":"낮은순")+" (후기 부족으로 평균이 없는 인력은 마지막)"
            :"조회 기간 전체를 활동 가능 일정으로 등록한 인력 "+(descending?"우선":"나중");
        basis.put("description",description+", 동률은 항상 같은 순서로 표시");return basis;
    }

    /** Remaining request slots for the snapshot, using the same rule as match request creation: up to 3 active caregivers per child and schedule, none after a confirmation. */
    private Map<String,Object> slots(String snapshotId,long[] schedule,Set<String> requested) {
        List<Object[]> copies=matches.childReferences(snapshotId);
        if(copies.isEmpty()||copies.size()>100)throw new CaregiverPublicProfileFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");
        Map<String,Set<String>> active=new LinkedHashMap<>();for(Object[] copy:copies)active.put((String)copy[1],new HashSet<>());
        boolean confirmed=false;
        for(Object[] row:matches.counts(active.keySet(),schedule[0],schedule[1])) {
            if("CONFIRMED".equals(row[1]))confirmed=true;
            active.get((String)row[0]).add((String)row[2]);requested.add((String)row[2]);
        }
        int count=0;for(Set<String> caregivers:active.values())count=Math.max(count,caregivers.size());
        Map<String,Object> result=new LinkedHashMap<>();result.put("demandSnapshotId",snapshotId);result.put("max",3);result.put("activeCount",count);
        result.put("remainingSlots",confirmed?0:Math.max(0,3-count));result.put("alreadyConfirmed",confirmed);return result;
    }
    private long[] schedule(String payload) {
        try{JsonNode node=json.readTree(payload),start=node.get("careStartAt"),end=node.get("careEndAt");
            if(start==null||end==null||!start.isIntegralNumber()||!end.isIntegralNumber()||!start.canConvertToLong()||!end.canConvertToLong()
                ||start.longValue()<MIN_EPOCH||end.longValue()>MAX_EPOCH||end.longValue()<=start.longValue())throw new IllegalArgumentException();
            return new long[]{start.longValue(),end.longValue()};
        }catch(IOException|RuntimeException failure){throw new CaregiverPublicProfileFailure(503,"MATCH_SNAPSHOT_UNAVAILABLE");}
    }
    private List<String> list(Object value) {
        List<String> result=new ArrayList<>();
        if(value instanceof List)for(Object element:(List<?>)value)if(element instanceof String)result.add((String)element);
        return result;
    }
    private int integer(String value,int fallback,int min,int max,String code) {
        if(value==null||value.isEmpty())return fallback;
        try{int number=Integer.parseInt(value);if(number<min||number>max)throw new NumberFormatException();return number;}
        catch(NumberFormatException failure){throw new CaregiverPublicProfileFailure(400,code);}
    }
    private String text(String value,int max) {
        if(value==null||value.isEmpty())return null;
        if(value.trim().isEmpty()||value.length()>max)throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_FILTER");
        return value;
    }
    private BigDecimal rate(String value) {
        if(value==null||value.isEmpty())return null;
        try{BigDecimal number=new BigDecimal(value);if(number.signum()<0||number.compareTo(new BigDecimal("999999999.99"))>0)throw new NumberFormatException();return number;}
        catch(NumberFormatException failure){throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_FILTER");}
    }
    private boolean bool(String value) {
        if(value==null||value.isEmpty()||"false".equals(value))return false;
        if("true".equals(value))return true;
        throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_FILTER");
    }
    private Long epoch(String value) {
        if(value==null||value.isEmpty())return null;
        try{long number=Long.parseLong(value);if(number<MIN_EPOCH||number>MAX_EPOCH)throw new NumberFormatException();return number;}
        catch(NumberFormatException failure){throw new CaregiverPublicProfileFailure(400,"INVALID_CAREGIVER_PERIOD");}
    }
    private Map<String,Object> read(String content) {
        try{return json.readValue(content,Map.class);}catch(IOException failure){throw new CaregiverPublicProfileFailure(503,"PUBLIC_PROFILE_STORAGE_UNAVAILABLE");}
    }
}
